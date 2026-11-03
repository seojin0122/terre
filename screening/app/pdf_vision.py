"""PDFium으로 원문 페이지를 렌더링하고 이미지 해석을 문자 인용과 구분한다."""
import io
import math
import threading
from pathlib import Path
import pypdfium2 as pdfium
from pypdfium2 import raw

# PDFium의 스레드 안전성을 위해 프로세스 안의 렌더링만 직렬화한다.
_RENDER_LOCK = threading.Lock()
MAX_IMAGE_PAGES = 20
MAX_IMAGE_BYTES = 12 * 1024 * 1024


def images_for_pdf(path: Path, only_page: int | None = None) -> dict[int, bytes]:
    from .pdf_screen import AnalysisError
    result = {}
    with _RENDER_LOCK:
        try:
            with pdfium.PdfDocument(path) as document:
                if only_page is not None and not 1 <= only_page <= len(document):
                    raise AnalysisError("PAGE_NOT_FOUND")
                numbers = range(len(document)) if only_page is None else [only_page - 1]
                for index in numbers:
                    page = document[index]
                    try:
                        if only_page is None and not any(page.get_objects(filter=[raw.FPDF_PAGEOBJ_IMAGE])):
                            continue
                        if len(result) >= MAX_IMAGE_PAGES:
                            raise AnalysisError("VISUAL_DOCUMENT_LIMIT")
                        width, height = page.get_size()
                        if not all(math.isfinite(n) and n > 0 for n in (width, height)):
                            raise AnalysisError("INVALID_PDF")
                        bitmap = page.render(scale=min(2, 1600 / max(width, height)))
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
