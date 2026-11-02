"""국가생물종목록의 원본 셀·열 순서와 표시 가능한 분류 정보 목록을 보존한다."""
from datetime import date, datetime, time
import hashlib
import json
from pathlib import Path
import posixpath
import re
import xml.etree.ElementTree as ET
from zipfile import ZipFile

import openpyxl


SAFE_HEADERS = {
    "ktsn", "no", "관리분류군", "분류군", "학명", "명명자", "명명년도", "명명연도", "대표국명", "국명",
    "종세부정보url", "종상세정보url", "상세정보url", "url", "계", "문", "강", "목", "과", "속", "종",
    "아계", "아문", "아강", "아목", "아과", "아속", "아종", "변종", "품종", "kingdom", "phylum", "class",
    "order", "family", "genus", "species", "subspecies", "scientificname", "author", "year", "taxongroup", "koreanname",
}
RANK_LABELS = {
    "kingdom": "계", "phylum": "문", "class": "강", "order": "목", "family": "과", "genus": "속",
    "subgenus": "아속", "species": "종", "subspecies": "아종", "variety": "변종", "forma": "품종",
    **{rank: rank for rank in ("계", "문", "강", "목", "과", "속", "아속", "종", "아종", "변종", "품종")},
}
SENSITIVE_HEADERS = re.compile(r"위도|경도|좌표|관측|위치|거리|latitude|longitude|coordinate|observation|location|distance", re.I)
MAIN_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
PACKAGE_NS = "http://schemas.openxmlformats.org/package/2006/relationships"
KEY_VERSION = 2


def normalized_header(value):
    return re.sub(r"[\s_()·.-]", "", str(value or "")).lower()


def cell_value(cell):
    value = cell.value
    if value is None and cell.data_type == "inlineStr":
        return ""
    return value.isoformat() if isinstance(value, (datetime, date, time)) else value


def safe_header(headers):
    if any(SENSITIVE_HEADERS.search(str(h or "")) for h in headers):
        return False
    normalized = normalized_header(next((h for h in reversed(headers) if h is not None and str(h).strip()), ""))
    return (normalized in SAFE_HEADERS
            or normalized_header(headers[0] if headers else None) in RANK_LABELS and normalized in {"name", "subsp", "var", "f"}
            or bool(re.fullmatch(r"(아계|아문|아강|아목|아과|아속|아종|변종|품종|계|문|강|목|과|속|종)(명|국명|학명|영문명)", normalized)))


def _header_contexts(header_rows):
    previous_parent = None
    for top, child in zip(*header_rows):
        if top is not None and str(top).strip():
            previous_parent = top
        context = top
        if (top is None or not str(top).strip()) and child is not None and str(child).strip():
            context = previous_parent
        yield top, child, context


def display_columns(header_rows):
    result, repeats = [], {}
    for index, (top, child, context) in enumerate(_header_contexts(header_rows)):
        # 빈 상단 셀의 하위 제목도 상위 분류/비공개 문맥이 달라지면 다른 필드다.
        original = [top, child]
        encoded = json.dumps([KEY_VERSION, original, context], ensure_ascii=False, separators=(",", ":"), allow_nan=False)
        occurrence = repeats.get(encoded, 0)
        repeats[encoded] = occurrence + 1
        key = "source." + hashlib.sha256((encoded + ":" + str(occurrence)).encode()).hexdigest()[:20]
        rank = RANK_LABELS.get(normalized_header(context))
        if rank and child is not None and str(child).strip():
            term = {"name": "학명", "subsp": "표기 (subsp.)", "var": "표기 (var.)", "f": "표기 (f.)"}.get(
                normalized_header(child), str(child).strip())
            label = f"{rank} · {term}"
        else:
            parts = dict.fromkeys(str(v).strip() for v in (context, child) if v is not None and str(v).strip())
            label = " · ".join(parts) or f"열 {index + 1}"
        result.append({"key": key, "index": index, "headers": original,
                       "label": label, "allowed": safe_header([context, child])})
    counts = {}
    for column in result:
        counts[column["label"]] = counts.get(column["label"], 0) + 1
    for index, column in enumerate(result):
        if counts[column["label"]] > 1:
            column["label"] += f" (열 {index + 1})"
    return result


def _hyperlinks(path, sheet_name):
    # read_only 셀에는 링크가 없으므로 XLSX의 관계 정보만 읽고 외부 주소를 열지 않는다.
    with ZipFile(path) as archive:
        workbook = ET.fromstring(archive.read("xl/workbook.xml"))
        sheet = next(s for s in workbook.findall(f"{{{MAIN_NS}}}sheets/{{{MAIN_NS}}}sheet") if s.get("name") == sheet_name)
        sheet_id = sheet.get(f"{{{REL_NS}}}id")
        relationships = ET.fromstring(archive.read("xl/_rels/workbook.xml.rels"))
        target = next(r.get("Target") for r in relationships if r.get("Id") == sheet_id)
        sheet_path = target.lstrip("/") if target.startswith("/") else posixpath.normpath(posixpath.join("xl", target))
        relationship_path = posixpath.join(posixpath.dirname(sheet_path), "_rels", posixpath.basename(sheet_path) + ".rels")
        links = {}
        targets = {}
        if relationship_path in archive.namelist():
            targets = {r.get("Id"): r.get("Target") for r in ET.fromstring(archive.read(relationship_path))}
        with archive.open(sheet_path) as stream:
            for _, element in ET.iterparse(stream, events=("end",)):
                if element.tag == f"{{{MAIN_NS}}}hyperlink":
                    link = {k: element.get(k) for k in ("location", "display", "tooltip") if element.get(k) is not None}
                    target = targets.get(element.get(f"{{{REL_NS}}}id"))
                    if target is not None:
                        link["target"] = target
                    links[element.get("ref")] = link
                element.clear()
        return links


def read_catalog(path, sheet_name="62,604종"):
    path = Path(path)
    with path.open("rb") as stream:
        fingerprint = hashlib.file_digest(stream, "sha256").hexdigest()
    workbook = openpyxl.load_workbook(path, read_only=True, data_only=False)
    try:
        worksheet = workbook[sheet_name]
        width = worksheet.max_column
        if width < 30:
            raise ValueError("국가생물종목록에 필요한 열이 없습니다")
        header_cells = list(worksheet.iter_rows(min_row=1, max_row=2, max_col=width))
        headers = [[cell_value(c) for c in row] for row in header_cells]
        columns = display_columns(headers)
        for index, column in enumerate(columns):
            if any(row[index].data_type in {"f", "e"} for row in header_cells):
                column["allowed"] = False
        links, rows = _hyperlinks(path, sheet_name), {}
        for row_no, cells in enumerate(worksheet.iter_rows(min_row=3, max_col=width), start=3):
            values = [cell_value(cell) for cell in cells]
            if not any(v is not None for v in values):
                continue
            if any(cells[i].data_type in {"f", "e"} for i in (0, 2, 26, 29)):
                raise ValueError("국가생물종목록 검색용 필수 열에 수식 또는 오류가 있습니다")
            ktsn, group, scientific, korean = values[0], values[2], values[26], values[29]
            scientific = str(scientific).strip() if scientific is not None and str(scientific).strip() else None
            if ktsn is None or not str(ktsn).strip() or not (korean or scientific):
                raise ValueError("국가생물종목록의 종 번호 또는 종 이름이 없습니다")
            payload = {"keyVersion": KEY_VERSION, "fileName": path.name, "sheetName": sheet_name, "fileSha256": fingerprint, "sourceRow": row_no,
                       "headers": headers, "fieldKeys": [c["key"] for c in columns], "values": values}
            cell_types, number_formats, hyperlinks = {}, {}, {}
            for i, cell in enumerate(cells):
                if cell.value is not None or cell.data_type == "inlineStr":
                    cell_types[str(i)] = cell.data_type
                if cell.number_format != "General":
                    number_formats[str(i)] = cell.number_format
                coordinate = f"{openpyxl.utils.get_column_letter(i + 1)}{row_no}"
                if coordinate in links:
                    hyperlinks[str(i)] = links[coordinate]
                if cell.data_type in {"f", "e"}:
                    columns[i]["allowed"] = False
            payload.update(cellTypes=cell_types, numberFormats=number_formats, hyperlinks=hyperlinks)
            json.dumps(payload, ensure_ascii=False, allow_nan=False)
            ktsn = str(ktsn).strip()
            value = (ktsn, str(korean or scientific).strip(), scientific, group, payload)
            if ktsn in rows:
                previous = rows[ktsn][4]
                if {k: v for k, v in previous.items() if k != "sourceRow"} != {k: v for k, v in payload.items() if k != "sourceRow"}:
                    raise ValueError("같은 KTSN에 서로 다른 원본 행이 있습니다")
            else:
                rows[ktsn] = value
        # 뒤쪽 행의 수식/오류로 금지된 열도 앞쪽 모든 행에 같은 원본별 허용 목록을 남긴다.
        allowed_keys = [column["key"] for column in columns if column["allowed"]]
        for row in rows.values():
            row[4]["displayAllowedKeys"] = allowed_keys
        with path.open("rb") as stream:
            if fingerprint != hashlib.file_digest(stream, "sha256").hexdigest():
                raise ValueError("읽는 동안 국가생물종목록 파일이 변경됐습니다")
        return columns, rows
    finally:
        workbook.close()


def upsert_source_columns(cur, columns):
    cur.execute("UPDATE species_source_column SET active=false")
    cur.executemany("""INSERT INTO species_source_column
        (field_key,column_index,original_headers,label,display_allowed,active) VALUES (%s,%s,%s::jsonb,%s,%s,true)
        ON CONFLICT (field_key) DO UPDATE SET column_index=EXCLUDED.column_index,
            original_headers=EXCLUDED.original_headers,label=EXCLUDED.label,display_allowed=EXCLUDED.display_allowed,active=true""",
        [(c["key"], c["index"], json.dumps(c["headers"], ensure_ascii=False), c["label"], c["allowed"]) for c in columns])
