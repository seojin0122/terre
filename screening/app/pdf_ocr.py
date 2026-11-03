"""Read text from a selected PDF region without changing the source file."""
import math
import os
import re
from functools import lru_cache
from hashlib import file_digest
from pathlib import Path
from threading import Lock
from typing import Annotated, Literal

import pypdfium2 as pdfium
from fastapi import HTTPException
from PIL import Image
from pydantic import Field, model_validator

from app.pdf_models import PageRequest, StrictModel
from app.pdf_screen import AnalysisError, resolve_pdf
from app.pdf_vision import PDFIUM_LOCK, visible_annotations

MAX_SOURCE_BYTES = 512 * 1024 * 1024
MAX_RENDER_SIDE = 3000
MAX_DETECTION_SIDE = 2400
_OCR_LOCK = Lock()

# shortcut: use explicit text labels until the OCR path can verify table headers and columns.
_SPECIES_LIST = re.compile(
    r"^(\s*[-•]?\s*(?:(?:확인된|관찰된)\s*)?"
    r"(?:종명|포유류|법정\s*보호종|보호종)\s*[:：]\s*)([^;；\r\n]*)"
)
_LISTED_LIFE = re.compile(r"(^|[,，·ㆍ]\s*)삶(?=\s*(?:[,，·ㆍ]|$))")
_PROTECTED_SPECIES_COUNT = re.compile(
    r"((?<!\w)법정\s*보호종(?:인|은|으로는)?\s*[:：]?\s+"
    r"(?:수달\s*[,，·ㆍ]\s*)?)삶(?=\s+(?:총\s*)?[0-9]+\s*종(?!류))"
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
    source: Literal["PDF_TEXT", "OCR"]
    blocks: list[TextBlock]


@lru_cache(maxsize=1)
def paddle_engine():
    from paddleocr import PaddleOCR

    return PaddleOCR(
        device=os.getenv("OCR_DEVICE", "gpu:0"),
        text_detection_model_name="PP-OCRv5_server_det",
        text_recognition_model_name="korean_PP-OCRv5_mobile_rec",
        use_doc_orientation_classify=False,
        use_doc_unwarping=False,
        use_textline_orientation=False,
        text_det_limit_side_len=MAX_DETECTION_SIDE,
        text_det_limit_type="max",
    )


def predict_lines(image: Image.Image):
    import numpy as np

    # PaddleOCR accepts a BGR image array.
    result, = paddle_engine().predict(np.asarray(image)[:, :, ::-1].copy())
    return zip(result["rec_texts"], result["rec_polys"], result["rec_scores"], strict=True)


def suggest_species_text(text: str) -> str | None:
    if "삶" not in text or "\n" in text or "\r" in text:
        return None
    suggested = _SPECIES_LIST.sub(
        lambda match: match[1] + _LISTED_LIFE.sub(r"\g<1>삵", match[2]), text,
    )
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


def extract_pdf_region(req: OcrRequest, root: Path) -> OcrResponse:
    try:
        path = resolve_pdf(req.filePath, req.fileName, root, max_bytes=MAX_SOURCE_BYTES)
        with path.open("rb") as stream:
            # Hash and render through the same handle even if the path is replaced.
            if os.fstat(stream.fileno()).st_size > MAX_SOURCE_BYTES:
                raise AnalysisError("DOCUMENT_LIMIT")
            fingerprint = file_digest(stream, "sha256").hexdigest()
            if req.expectedSha256 and req.expectedSha256 != fingerprint:
                raise AnalysisError("FILE_UNAVAILABLE")
            stream.seek(0)
            with PDFIUM_LOCK, pdfium.PdfDocument(stream) as document:
                if req.page > len(document):
                    raise AnalysisError("PAGE_NOT_FOUND")
                page = document[req.page - 1]
                visible_annotations(page)
                dimensions = page.get_size()
                if not all(math.isfinite(side) and side > 0 for side in dimensions):
                    raise AnalysisError("INVALID_PDF")
                bitmap = page.render(scale=min(8, MAX_RENDER_SIDE / max(dimensions)),
                                     limit_image_cache=True)
                width, height = bitmap.width, bitmap.height
                left, top, right, bottom = req.region
                crop = (math.floor(left * width), math.floor(top * height),
                        math.ceil(right * width), math.ceil(bottom * height))
                convert = bitmap.get_posconv(page)
                x1, y1 = convert.to_page(*crop[:2])
                x2, y2 = convert.to_page(*crop[2:])
                textpage = page.get_textpage()
                native_text = textpage.get_text_bounded(
                    min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2),
                ).strip()
                if native_text:
                    return OcrResponse(fileSha256=fingerprint, page=req.page, source="PDF_TEXT",
                                       blocks=[TextBlock(text=native_text, region=req.region,
                                                         confidence=None)])
                with bitmap.to_pil().convert("RGB") as rendered:
                    image = rendered.crop(crop)
        with image:
            blocks = recognize(image, crop, (width, height))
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
