"""PDFium으로 원문 페이지를 렌더링하고 이미지 해석을 문자 인용과 구분한다."""
import io
import math
import threading
from pathlib import Path
from typing import BinaryIO
import pypdfium2 as pdfium
from pypdfium2 import raw

# PDFium의 스레드 안전성을 위해 프로세스 안의 렌더링만 직렬화한다.
PDFIUM_LOCK = threading.Lock()
MAX_IMAGE_PAGES = 20
MAX_IMAGE_BYTES = 12 * 1024 * 1024
OBJECT_DEPTH = 15


def visible_annotations(page, bounds=None) -> bool:
    from .pdf_screen import AnalysisError
    visible = False
    hidden = raw.FPDF_ANNOT_FLAG_HIDDEN | raw.FPDF_ANNOT_FLAG_INVISIBLE | raw.FPDF_ANNOT_FLAG_NOVIEW
    count = raw.FPDFPage_GetAnnotCount(page)
    if count < 0:
        raise AnalysisError("VISUAL_RENDER_FAILED")
    for index in range(count):
        annotation = raw.FPDFPage_GetAnnot(page, index)
        if not annotation:
            raise AnalysisError("VISUAL_RENDER_FAILED")
        try:
            subtype = raw.FPDFAnnot_GetSubtype(annotation)
            if subtype == raw.FPDF_ANNOT_REDACT:
                # 가림 주석은 원문 삭제가 아니다. 적용되지 않은 파일을 모델로 보내지 않는다.
                raise AnalysisError("UNAPPLIED_REDACTION")
            if subtype in {raw.FPDF_ANNOT_STAMP, raw.FPDF_ANNOT_WATERMARK, raw.FPDF_ANNOT_WIDGET,
                           raw.FPDF_ANNOT_INK, raw.FPDF_ANNOT_FREETEXT} and not raw.FPDFAnnot_GetFlags(annotation) & hidden:
                if bounds is not None:
                    rect = raw.FS_RECTF()
                    if raw.FPDFAnnot_GetRect(annotation, rect):
                        left, bottom, right, top = bounds
                        if (rect.right <= left or rect.left >= right
                                or rect.top <= bottom or rect.bottom >= top):
                            continue
                visible = True
        finally:
            raw.FPDFPage_CloseAnnot(annotation)
    return visible


def check_document_annotations(path: Path, page_count: int) -> None:
    from .pdf_screen import AnalysisError
    with PDFIUM_LOCK:
        try:
            with pdfium.PdfDocument(path) as document:
                if len(document) != page_count:
                    raise AnalysisError("VISUAL_PAGE_COUNT_MISMATCH")
                for index in range(page_count):
                    page = document[index]
                    try:
                        visible_annotations(page)
                    finally:
                        page.close()
        except AnalysisError:
            raise
        except Exception:
            raise AnalysisError("VISUAL_RENDER_FAILED") from None


def images_for_pdf(path: Path | bytes | BinaryIO, only_page: int | None = None, *,
                   page_text: list[str] | None = None, first_page: int = 1) -> dict[int, bytes]:
    from .pdf_screen import AnalysisError
    result = {}
    with PDFIUM_LOCK:
        try:
            with pdfium.PdfDocument(path) as document:
                document.init_forms()
                if page_text is not None and not 1 <= first_page <= first_page + len(page_text) - 1 <= len(document):
                    raise AnalysisError("VISUAL_PAGE_COUNT_MISMATCH")
                if only_page is not None and not 1 <= only_page <= len(document):
                    raise AnalysisError("PAGE_NOT_FOUND")
                if only_page is not None:
                    numbers = [only_page - 1]
                elif page_text is None:
                    numbers = range(len(document))
                else:
                    numbers = range(first_page - 1, first_page - 1 + len(page_text))
                for index in numbers:
                    page = document[index]
                    try:
                        annotated = visible_annotations(page)
                        if only_page is None and not annotated:
                            textless = page_text is not None and not page_text[index - first_page + 1].strip()
                            # 깊은 폼 안쪽은 객체 탐색에서 잘릴 수 있어 경계 폼도 렌더링한다.
                            if not any(textless or obj.type == raw.FPDF_PAGEOBJ_IMAGE
                                       or (obj.type == raw.FPDF_PAGEOBJ_FORM and obj.level == OBJECT_DEPTH - 1)
                                       for obj in page.get_objects(
                                           filter=None if textless else [raw.FPDF_PAGEOBJ_IMAGE, raw.FPDF_PAGEOBJ_FORM],
                                           max_depth=OBJECT_DEPTH)):
                                continue
                        if len(result) >= MAX_IMAGE_PAGES:
                            raise AnalysisError("VISUAL_DOCUMENT_LIMIT")
                        width, height = page.get_size()
                        if not all(math.isfinite(n) and n > 0 for n in (width, height)):
                            raise AnalysisError("INVALID_PDF")
                        bitmap = page.render(scale=min(8, 1599 / max(width, height)), limit_image_cache=True)
                        try:
                            output = io.BytesIO()
                            image = bitmap.to_pil().convert("RGB")
                            image.save(output, format="JPEG", quality=85)
                            image.close()
                        finally:
                            bitmap.close()
                        result[index + 1] = output.getvalue()
                        if sum(map(len, result.values())) > MAX_IMAGE_BYTES:
                            raise AnalysisError("VISUAL_DOCUMENT_LIMIT")
                    finally:
                        page.close()
        except AnalysisError:
            raise
        except Exception:
            raise AnalysisError("VISUAL_RENDER_FAILED") from None
    return result
