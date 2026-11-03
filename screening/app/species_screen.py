"""Find protected species mentions in project documents using local rules."""

import re
import unicodedata
from pathlib import Path
from typing import Literal
from xml.etree import ElementTree as ET
from zipfile import BadZipFile, ZipFile

from fastapi import HTTPException
from pydantic import Field

from app.pdf_models import StrictModel
from app.pdf_screen import AnalysisError, MAX_CHARS, read_pdf_pages, resolve_document


EXTRACTOR = "rules:species-name-match/1"
MAX_MENTIONS = 2000
MAX_PDF_PAGES = 500
MAX_XML_BYTES = 4 * 1024 * 1024
MAX_DOCX_UNITS = 20_000
DOCX_GROUP_CHARS = 3000
PARTICLES = frozenset("이가은는을를의과와도만로에")
LOCATION_TEXT = re.compile(
    r"위도|경도|좌표|동경|북위|서경|남위|지오[\s_-]*해시"
    r"|\b(?:gps|latitude|longitude|lat|lon|lng|utm|mgrs|geo[\s_-]*hash|plus[\s_-]*code)\b"
    r"|(?<![a-z0-9])[bcdefghjkmnpqrstuvwxyz]{7,12}(?![a-z0-9])"
    r"|(?<![a-z0-9])[cfghjmpqrvwx]{2,8}\+[cfghjmpqrvwx]{2,7}(?![a-z0-9])",
    re.I,
)
W = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"
CT = "{http://schemas.openxmlformats.org/package/2006/content-types}"
DOCX_CONTENT = "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"


class SpeciesItem(StrictModel):
    ktsn: str = Field(min_length=1, max_length=20)
    name: str = Field(min_length=1, max_length=200)
    grade: str | None = Field(default=None, max_length=4)


class SpeciesRequest(StrictModel):
    filePath: str = Field(min_length=1, max_length=1000)
    fileName: str = Field(min_length=1, max_length=300)
    species: list[SpeciesItem] = Field(max_length=5000)


class Mention(SpeciesItem):
    page: str
    count: int
    quote: str | None


class SpeciesResponse(StrictModel):
    fileKind: Literal["PDF", "DOCX"]
    units: int
    extractor: str = EXTRACTOR
    mentions: list[Mention]
    warnings: list[str]


class NoDoctype(ET.TreeBuilder):
    def doctype(self, name, pubid, system):
        raise AnalysisError("INVALID_DOCX")


def xml_part(doc: ZipFile, part: str, limit: int) -> ET.Element:
    if doc.getinfo(part).file_size > limit:
        raise AnalysisError("DOCUMENT_LIMIT")
    with doc.open(part) as entry:
        data = entry.read(limit + 1)
    if len(data) > limit:
        raise AnalysisError("DOCUMENT_LIMIT")
    return ET.fromstring(data, parser=ET.XMLParser(target=NoDoctype()))


def paragraph_text(para: ET.Element) -> str:
    parts = [(node.text or "") if node.tag == W + "t" else " "
             for node in para.iter() if node.tag in {W + "t", W + "tab", W + "br", W + "cr"}]
    return " ".join("".join(parts).split())


def docx_units(body: ET.Element):
    for child in body:
        if child.tag == W + "p":
            yield paragraph_text(child)
        elif child.tag == W + "tbl":
            # The reference counts a row, including all its cells, as one source unit.
            previous_merges = {}
            for row in child.findall(W + "tr"):
                merges = {}
                before = row.find(f"{W}trPr/{W}gridBefore")
                column = int(before.get(W + "val", "0")) if before is not None else 0
                cells = []
                for cell in row.findall(W + "tc"):
                    span = cell.find(f"{W}tcPr/{W}gridSpan")
                    width = int(span.get(W + "val", "1")) if span is not None else 1
                    merge = cell.find(f"{W}tcPr/{W}vMerge")
                    if merge is not None and merge.get(W + "val", "continue") == "continue":
                        text = previous_merges.get(column, "")
                    else:
                        text = " ".join(filter(None, map(paragraph_text, cell.findall(W + "p"))))
                    if merge is not None:
                        merges[column] = text
                    column += width
                    if text and (not cells or cells[-1] != text):
                        cells.append(text)
                previous_merges = merges
                yield " | ".join(cells)


def docx_pages(path: Path) -> tuple[list[tuple[str, str]], int]:
    try:
        with ZipFile(path) as doc:
            types = xml_part(doc, "[Content_Types].xml", 64 * 1024)
            if not any(t.get("PartName") == "/word/document.xml" and t.get("ContentType") == DOCX_CONTENT
                       for t in types.findall(CT + "Override")):
                raise AnalysisError("INVALID_DOCX")
            body = xml_part(doc, "word/document.xml", MAX_XML_BYTES).find(W + "body")
        if body is None:
            raise AnalysisError("INVALID_DOCX")
        units = []
        chars = 0
        for text in docx_units(body):
            if text:
                units.append(text)
                chars += len(text)
                if len(units) > MAX_DOCX_UNITS or chars > MAX_CHARS:
                    raise AnalysisError("DOCUMENT_LIMIT")
    except AnalysisError:
        raise
    except (OSError, ValueError, KeyError, RuntimeError, ET.ParseError, BadZipFile):
        raise AnalysisError("INVALID_DOCX") from None

    pages = []
    group = []
    start, size = 1, 0
    for i, unit in enumerate(units, 1):
        group.append(unit)
        size += len(unit) + 1
        if size >= DOCX_GROUP_CHARS:
            pages.append((docx_ref(start, i), "\n".join(group)))
            group, start, size = [], i + 1, 0
    if group:
        pages.append((docx_ref(start, len(units)), "\n".join(group)))
    return pages, len(units)


def docx_ref(first: int, last: int) -> str:
    return f"단락 {first}" if first == last else f"단락 {first}-{last}"


def contains_location(text: str) -> bool:
    normalized = unicodedata.normalize("NFKC", text)
    normalized = "".join(ch for ch in normalized if unicodedata.category(ch) != "Cf")
    return any(ch.isnumeric() for ch in normalized) or LOCATION_TEXT.search(normalized) is not None


def find_mentions(pages: list[tuple[str, str]], species: list[SpeciesItem]) -> list[Mention]:
    # Match each spelling once. A spelling shared by catalog entries keeps each KTSN.
    by_name: dict[str, dict[str, SpeciesItem]] = {}
    for item in species:
        key = unicodedata.normalize("NFC", item.name.strip())
        if key:
            by_name.setdefault(key, {})[item.ktsn] = item
    if not by_name:
        return []
    patterns = [(name, re.compile(re.escape(name))) for name in sorted(by_name, key=lambda name: (-len(name), name))]
    mentions = []
    for ref, raw in pages:
        text = unicodedata.normalize("NFC", " ".join(raw.split()))
        for name, pattern in patterns:
            # A longer spelling at the same position must not consume a shorter name's hit.
            count, first = 0, 0
            for match in pattern.finditer(text):
                start, end = match.span()
                if start and "가" <= text[start - 1] <= "힣":
                    continue
                if len(name) == 1 and end < len(text) and "가" <= text[end] <= "힣" and text[end] not in PARTICLES:
                    continue
                if count == 0:
                    first = start
                count += 1
            if count == 0:
                continue
            start, end = max(0, first - 60), first + len(name) + 60
            # Inspect across the excerpt edges so clipping a location code cannot hide its format.
            quote = None if contains_location(text[max(0, start - 12):end + 12]) else text[start:end]
            for item in by_name[name].values():
                mentions.append(Mention(ktsn=item.ktsn, name=item.name, grade=item.grade, page=ref, count=count, quote=quote))
                if len(mentions) > MAX_MENTIONS:
                    raise AnalysisError("DOCUMENT_LIMIT")
    return mentions


def screen_species(req: SpeciesRequest, root: Path) -> SpeciesResponse:
    try:
        suffix = Path(req.fileName).suffix.lower()
        warnings = []
        if suffix == ".pdf":
            texts, units = read_pdf_pages(req.filePath, req.fileName, root,
                                          page_limit=MAX_PDF_PAGES, allow_partial=True)
            pages = [(f"p.{i}", value) for i, value in enumerate(texts, 1)]
            kind = "PDF"
            if len(texts) < units:
                warnings.append(f"PDF_PARTIAL:{len(texts)}")
        elif suffix == ".docx":
            path = resolve_document(req.filePath, root)
            if path.suffix.lower() != suffix:
                raise AnalysisError("UNSUPPORTED_FILE")
            pages, units = docx_pages(path)
            kind = "DOCX"
        else:
            raise AnalysisError("UNSUPPORTED_FILE")
        if not warnings and not any(text.strip() for _, text in pages):
            warnings.append("NO_TEXT")
        return SpeciesResponse(fileKind=kind, units=units, mentions=find_mentions(pages, req.species), warnings=warnings)
    except AnalysisError as error:
        status = {"UNSUPPORTED_FILE": 415, "FILE_UNAVAILABLE": 404, "DOCUMENT_LIMIT": 413}.get(error.code, 422)
        raise HTTPException(status_code=status, detail=error.code) from None
