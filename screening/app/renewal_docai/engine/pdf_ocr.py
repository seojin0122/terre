"""Read text from a selected PDF region without changing the source file."""
import math
import os
import re
from contextlib import closing, contextmanager
from ctypes import c_float, c_int, c_uint
from functools import lru_cache
from hashlib import file_digest
from pathlib import Path
from threading import Lock
from typing import Annotated, Literal
from unicodedata import normalize

import pypdfium2 as pdfium
from fastapi import HTTPException
from PIL import Image
from pypdfium2 import raw
from pydantic import Field, model_validator

from .pdf_models import PageRequest, StrictModel
from .pdf_screen import AnalysisError, resolve_pdf
from .pdf_vision import OBJECT_DEPTH, PDFIUM_LOCK, visible_annotations

MAX_SOURCE_BYTES = 512 * 1024 * 1024
MAX_RENDER_SIDE = 3000
MAX_DETECTION_SIDE = 2400
_OCR_LOCK = Lock()

# shortcut: use explicit text labels until the OCR path can verify table headers and columns.
_SPECIES_LIST = re.compile(
    r"^[ \t]*(?:[-•]\s*)?(?P<label>(?:(?:확인된|관찰된)\s*)?"
    r"(?:종명|포유류|법정\s*보호종|보호종))\s*[:：]\s*"
)
_SEPARATOR = r"[,，·ㆍ/／、]"
_COMPANION_SPECIES = ("수달", "담비")
_LIST_END = re.compile(
    rf"[;；]|(?:^|(?<=\s)|{_SEPARATOR})\s*[\w-]{{1,24}}"
    r"(?:\s*[（(][^()（）:：;；]{1,24}[)）])?\s*[:：]"
)
_LISTED_LIFE = re.compile(rf"(^|{_SEPARATOR}\s*)삶(?=\s*(?:{_SEPARATOR}|[.!?。]?\s*$))")
_PROTECTED_SPECIES_COUNT = re.compile(
    r"((?<!\w)법정\s*보호종(?:인|은|으로는)?(?:\s*[:：]\s*|\s+)"
    rf"(?:(?:{'|'.join(_COMPANION_SPECIES)})\s*{_SEPARATOR}\s*)?)"
    r"삶(?=\s*(?:총\s*)?[0-9]+\s*종(?!류))"
)

UnitFraction = Annotated[float, Field(ge=0, le=1, allow_inf_nan=False)]
Region = tuple[UnitFraction, UnitFraction, UnitFraction, UnitFraction]


class OcrRequest(PageRequest):
    page: int = Field(ge=1, strict=True)
    region: Region = (0.0, 0.0, 1.0, 1.0)

    @model_validator(mode="after")
    def ordered_region(self) -> "OcrRequest":
        left, top, right, bottom = self.region
        if left >= right or top >= bottom:
            raise ValueError("region must have positive width and height")
        return self


class TextBlock(StrictModel):
    text: str
    region: Region
    confidence: UnitFraction | None
    suggestedText: str | None = Field(default=None, exclude_if=lambda value: value is None)


class OcrResponse(StrictModel):
    fileSha256: str
    page: int
    source: Literal["PDF_TEXT", "OCR", "MIXED"]
    blocks: list[TextBlock]


@lru_cache(maxsize=1)
def paddle_engine():
    from paddleocr import PaddleOCR

    device = os.getenv("OCR_DEVICE", "gpu:0")
    cpu_options = {}
    if device == "cpu":
        threads = int(os.getenv("OCR_CPU_THREADS", "2"))
        if not 1 <= threads <= 8:
            raise ValueError("OCR_CPU_THREADS must be between 1 and 8")
        cpu_options["cpu_threads"] = threads
    return PaddleOCR(
        device=device,
        text_detection_model_name="PP-OCRv5_server_det",
        text_recognition_model_name="korean_PP-OCRv5_mobile_rec",
        use_doc_orientation_classify=False,
        use_doc_unwarping=False,
        use_textline_orientation=False,
        text_det_limit_side_len=MAX_DETECTION_SIDE,
        text_det_limit_type="max",
        **cpu_options,
    )


def predict_lines(image: Image.Image):
    import numpy as np

    # PaddleOCR accepts a BGR image array.
    result, = paddle_engine().predict(np.asarray(image)[:, :, ::-1].copy())
    return zip(result["rec_texts"], result["rec_polys"], result["rec_scores"], strict=True)


def suggest_species_text(text: str) -> str | None:
    if "삶" not in text or "\n" in text or "\r" in text:
        return None
    suggested = text
    label = _SPECIES_LIST.match(text)
    if label:
        values = text[label.end():]
        boundary = _LIST_END.search(values)
        end = boundary.start() if boundary else len(values)
        items = values[:end]
        names = {item.strip().rstrip(".!?。").rstrip() for item in re.split(_SEPARATOR, items)}
        peers = names - {"", "삶", "삵"}
        if not label["label"].endswith("포유류") or (peers and peers.issubset(_COMPANION_SPECIES)):
            suggested = label[0] + _LISTED_LIFE.sub(r"\g<1>삵", items) + values[end:]
    suggested = _PROTECTED_SPECIES_COUNT.sub(r"\g<1>삵", suggested)
    return suggested if suggested != text else None


def recognize(image: Image.Image, crop: tuple[int, int, int, int],
              size: tuple[int, int]) -> list[TextBlock]:
    if not _OCR_LOCK.acquire(blocking=False):
        raise AnalysisError("OCR_BUSY")
    try:
        left, top, right, bottom = crop
        width, height = size
        blocks = []
        for text, polygon, score in predict_lines(image):
            if text.strip():
                xs, ys = zip(*polygon)
                region = (
                    min(right, max(left, left + float(min(xs)))) / width,
                    min(bottom, max(top, top + float(min(ys)))) / height,
                    min(right, max(left, left + float(max(xs)))) / width,
                    min(bottom, max(top, top + float(max(ys)))) / height,
                )
                blocks.append(TextBlock(
                    text=text, region=region, confidence=float(score),
                    suggestedText=suggest_species_text(text),
                ))
        return blocks
    except ImportError:
        raise AnalysisError("OCR_UNAVAILABLE") from None
    except Exception:
        raise AnalysisError("OCR_FAILED") from None
    finally:
        _OCR_LOCK.release()


def intersect(first, second):
    left, top = max(first[0], second[0]), max(first[1], second[1])
    right, bottom = min(first[2], second[2]), min(first[3], second[3])
    return (left, top, right, bottom) if left < right and top < bottom else None


def box_area(box) -> float:
    return (box[2] - box[0]) * (box[3] - box[1])


def in_page_coordinates(obj, value, transform):
    while obj is not None:
        value = transform(obj.get_matrix(), *value)
        obj = obj.container
    return value


def black_rectangle(obj):
    count = raw.FPDFPath_CountSegments(obj)
    if count not in (4, 5):
        return None
    fill, stroke = c_int(), raw.FPDF_BOOL()
    red, green, blue, alpha = (c_uint() for _ in range(4))
    if (not raw.FPDFPath_GetDrawMode(obj, fill, stroke) or not fill.value
            or not raw.FPDFPageObj_GetFillColor(obj, red, green, blue, alpha)
            or alpha.value != 255 or max(red.value, green.value, blue.value) > 16):
        return None
    points = []
    for index in range(count):
        segment = raw.FPDFPath_GetPathSegment(obj, index)
        expected = raw.FPDF_SEGMENT_LINETO if index else raw.FPDF_SEGMENT_MOVETO
        x, y = c_float(), c_float()
        if (not segment or raw.FPDFPathSegment_GetType(segment) != expected
                or not raw.FPDFPathSegment_GetPoint(segment, x, y)):
            return None
        point = in_page_coordinates(obj, (x.value, y.value), pdfium.PdfMatrix.on_point)
        points.append(tuple(round(coordinate, 5) for coordinate in point))
    xs, ys = zip(*points)
    corners = {(x, y) for x in (min(xs), max(xs)) for y in (min(ys), max(ys))}
    if len(corners) == 4 and set(points) == corners and all(
        x1 == x2 or y1 == y2 for (x1, y1), (x2, y2) in zip(points, points[1:] + points[:1])
    ):
        return min(xs), min(ys), max(xs), max(ys)
    return None


def reject_covered_text(page, bounds):
    # shortcut: recognize opaque black rectangles drawn over text until the source can verify redaction.
    earlier_text = []
    for obj in page.get_objects(filter=[raw.FPDF_PAGEOBJ_TEXT, raw.FPDF_PAGEOBJ_PATH],
                                max_depth=OBJECT_DEPTH):
        if obj.type == raw.FPDF_PAGEOBJ_TEXT:
            box = in_page_coordinates(obj.container, obj.get_bounds(), pdfium.PdfMatrix.on_rect)
            visible = intersect(bounds, box)
            if visible:
                earlier_text.append(visible)
        elif earlier_text:
            cover = black_rectangle(obj)
            if cover and any(intersect(cover, text) for text in earlier_text):
                raise AnalysisError("UNAPPLIED_REDACTION")


def needs_raster_ocr(page, bounds) -> bool:
    small_image = False
    for obj in page.get_objects(filter=[raw.FPDF_PAGEOBJ_IMAGE, raw.FPDF_PAGEOBJ_FORM],
                                max_depth=OBJECT_DEPTH):
        is_image = obj.type == raw.FPDF_PAGEOBJ_IMAGE
        if is_image or obj.level == OBJECT_DEPTH - 1:
            # Nested objects may use their form's coordinate system.
            while obj.container is not None:
                obj = obj.container
            image = obj.get_bounds()
            if not intersect(bounds, image):
                continue
            # shortcut: one small image on a text page counts as a logo until image content can be classified.
            if (small_image or not is_image
                    or max(image[2] - image[0], image[3] - image[1]) > 72
                    or box_area(image) > 0.02 * box_area(bounds)):
                return True
            small_image = True
    return False


def comparison_text(text: str) -> str:
    return " ".join(normalize("NFC", text).split())


def native_text_regions(textpage, convert, bounds, size):
    width, height = size
    for index in range(textpage.count_rects()):
        rect = intersect(bounds, textpage.get_rect(index))
        if rect is None:
            continue
        text = comparison_text(textpage.get_text_bounded(*rect))
        if not text:
            continue
        left, bottom, right, top = rect
        x1, y1 = convert.to_bitmap(left, bottom)
        x2, y2 = convert.to_bitmap(right, top)
        yield text, (min(x1, x2) / width, min(y1, y2) / height,
                     max(x1, x2) / width, max(y1, y2) / height)


def same_position(first, second) -> bool:
    overlap = intersect(first, second)
    return bool(overlap and box_area(overlap) >= 0.5 * max(box_area(first), box_area(second)))


def remove_native_duplicates(blocks: list[TextBlock], native_regions) -> list[TextBlock]:
    duplicates = set()
    for text, regions in native_regions.items():
        for region in regions:
            matches = []
            for index, block in enumerate(blocks):
                if block.suggestedText is not None:
                    continue
                overlap = intersect(block.region, region)
                if not overlap or box_area(overlap) < 0.5 * box_area(block.region):
                    continue
                if comparison_text(block.text) == text and same_position(block.region, region):
                    duplicates.add(index)
                else:
                    matches.append((index, block))
            if len(matches) < 2:
                continue
            matches.sort(key=lambda item: item[1].region[0])
            parts = [block for _, block in matches]
            top, bottom = max(b.region[1] for b in parts), min(b.region[3] for b in parts)
            # Detection boxes can overlap slightly even when the words are separate.
            adjacent = zip((block.region for block in parts), (block.region for block in parts[1:]))
            if (top >= bottom
                    or any(a[2] - b[0] > 0.25 * min(a[2] - a[0], b[2] - b[0]) for a, b in adjacent)
                    or comparison_text(" ".join(b.text for b in parts)) != text):
                continue
            combined = (parts[0].region[0], min(b.region[1] for b in parts),
                        max(b.region[2] for b in parts), max(b.region[3] for b in parts))
            if same_position(combined, region):
                duplicates.update(index for index, _ in matches)
    return [block for index, block in enumerate(blocks) if index not in duplicates]


@contextmanager
def open_pdf(stream, page_number):
    with PDFIUM_LOCK:
        document = pdfium.PdfDocument(stream)
        try:
            document.init_forms()
            if page_number > len(document):
                raise AnalysisError("PAGE_NOT_FOUND")
        except Exception:
            document.close()
            raise
    try:
        yield document
    finally:
        with PDFIUM_LOCK:
            document.close()


def extract_pdf_region(req: OcrRequest, root: Path) -> OcrResponse:
    try:
        path = resolve_pdf(req.filePath, req.fileName, root, max_bytes=MAX_SOURCE_BYTES)
        with path.open("rb") as stream:
            # Hash and render through the same handle even if the path is replaced.
            if os.fstat(stream.fileno()).st_size > MAX_SOURCE_BYTES:
                raise AnalysisError("DOCUMENT_LIMIT")
            with open_pdf(stream, req.page) as document:
                stream.seek(0)
                fingerprint = file_digest(stream, "sha256").hexdigest()
                if req.expectedSha256 and req.expectedSha256 != fingerprint:
                    raise AnalysisError("FILE_UNAVAILABLE")
                with PDFIUM_LOCK, closing(document[req.page - 1]) as page:
                    dimensions = page.get_size()
                    if not all(math.isfinite(side) and side > 0 for side in dimensions):
                        raise AnalysisError("INVALID_PDF")
                    bitmap = page.render(scale=min(8, MAX_RENDER_SIDE / max(dimensions)),
                                         limit_image_cache=True)
                    with closing(bitmap):
                        width, height = bitmap.width, bitmap.height
                        left, top, right, bottom = req.region
                        crop = (math.floor(left * width), math.floor(top * height),
                                math.ceil(right * width), math.ceil(bottom * height))
                        convert = bitmap.get_posconv(page)
                        x1, y1 = convert.to_page(*crop[:2])
                        x2, y2 = convert.to_page(*crop[2:])
                        bounds = (min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
                        annotated = visible_annotations(page, bounds)
                        native_block = None
                        native_regions = {}
                        with closing(page.get_textpage()) as textpage:
                            native_text = textpage.get_text_bounded(*bounds).strip()
                            if native_text:
                                reject_covered_text(page, bounds)
                                native_block = TextBlock(text=native_text, region=req.region, confidence=None)
                                if not annotated and not needs_raster_ocr(page, bounds):
                                    return OcrResponse(fileSha256=fingerprint, page=req.page, source="PDF_TEXT",
                                                       blocks=[native_block])
                                for text, region in native_text_regions(textpage, convert, bounds, (width, height)):
                                    native_regions.setdefault(text, []).append(region)
                        with bitmap.to_pil() as pixels, pixels.convert("RGB") as rendered:
                            image = rendered.crop(crop)
        with image:
            blocks = recognize(image, crop, (width, height))
        if native_block is not None:
            blocks = remove_native_duplicates(blocks, native_regions)
            return OcrResponse(fileSha256=fingerprint, page=req.page,
                               source="MIXED" if blocks else "PDF_TEXT",
                               blocks=[native_block, *blocks])
        return OcrResponse(fileSha256=fingerprint, page=req.page, source="OCR", blocks=blocks)
    except OSError:
        raise HTTPException(status_code=404, detail="FILE_UNAVAILABLE") from None
    except pdfium.PdfiumError:
        raise HTTPException(status_code=422, detail="INVALID_PDF") from None
    except AnalysisError as error:
        status = {
            "DOCUMENT_LIMIT": 413, "UNSUPPORTED_FILE": 415, "FILE_UNAVAILABLE": 404,
            "PAGE_NOT_FOUND": 404, "OCR_BUSY": 503, "OCR_UNAVAILABLE": 503, "OCR_FAILED": 503,
        }.get(error.code, 422)
        raise HTTPException(status_code=status, detail=error.code) from None
