"""AI 문서 분석 내부 경로. 서버(Spring)만 부른다. 실패는 {"code", "detail"} 로 돌려준다(후보 없음으로 바꾸지 않는다)."""
from __future__ import annotations

import logging
import os
import threading
from pathlib import Path
from typing import Literal

from fastapi import APIRouter, Response
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from .settings import get_settings
from .security import ScreenError, resolve_upload_path
from . import image, pdf

log = logging.getLogger("screening.docai")
router = APIRouter(prefix="/renewal-doc")

DOC_MAX_BYTES = int(os.environ.get("DOC_MAX_MB", "500")) * 1024 * 1024
DOC_MAX_PAGES = int(os.environ.get("DOC_MAX_PAGES", "500"))

_sha_cache: dict[tuple, str] = {}
_sha_lock = threading.Lock()


def error(status: int, code: str, detail: str) -> JSONResponse:
    return JSONResponse(status_code=status, content={"code": code, "detail": detail})


def checked_path(rel: str, expected_sha: str | None) -> Path:
    """업로드 폴더 안의 파일인지 확인하고, 지문이 분석 당시와 같은지 본다(같은 파일 크기 · 수정 시각이면 다시 계산하지 않는다)"""
    path = resolve_upload_path(rel, get_settings().upload_dir)
    if expected_sha:
        st = path.stat()
        key = (str(path), st.st_size, st.st_mtime_ns)
        with _sha_lock:
            sha = _sha_cache.get(key)
        if sha is None:
            sha = pdf.sha256_of(path)
            with _sha_lock:
                if len(_sha_cache) > 500:
                    _sha_cache.clear()
                _sha_cache[key] = sha
        if sha != expected_sha:
            raise pdf.DocError(409, "SOURCE_CHANGED", "분석한 뒤 원본 파일이 바뀌었어요.")
    return path


class InspectRequest(BaseModel):
    filePath: str = Field(min_length=1, max_length=1000)
    expectedSha256: str | None = Field(default=None, max_length=64)
    mime: Literal['application/pdf', 'image/jpeg', 'image/png'] = 'application/pdf'


CRLF, LF = chr(13) + chr(10), chr(10)

# 파일 전체 문제(다시 해도 같다): 실행을 끝내고 그 실행 후보는 쓰지 않는다
FILE_ERRORS = {"FILE_UNAVAILABLE", "EMPTY_FILE", "UNSUPPORTED_FILE", "INVALID_PDF", "ENCRYPTED_PDF", "DOCUMENT_LIMIT",
               "VISUAL_DOCUMENT_LIMIT", "VISUAL_PAGE_COUNT_MISMATCH", "VISUAL_RENDER_FAILED", "UNAPPLIED_REDACTION",
               "SOURCE_CHANGED", "PAGE_NOT_FOUND"}
FILE_MESSAGES = {"UNAPPLIED_REDACTION": "가림 처리가 적용되지 않은 부분이 있어요. PDF 편집기에서 가림을 적용한 뒤 다시 올려 주세요.",
                 "ENCRYPTED_PDF": "암호가 걸린 PDF 는 분석할 수 없어요.", "DOCUMENT_LIMIT": "문서가 분석 한도(500MB · 500쪽)를 넘어요.",
                 "EMPTY_FILE": "빈 파일이에요.", "UNSUPPORTED_FILE": "PDF 만 분석할 수 있어요.", "INVALID_PDF": "손상된 PDF 라 읽을 수 없어요."}


def engine_error(code: str) -> JSONResponse:
    status = 422 if code in FILE_ERRORS else 502
    if code in ("FILE_UNAVAILABLE", "PAGE_NOT_FOUND"):
        status = 404
    if code == "SOURCE_CHANGED":
        status = 409
    if code in ("ANALYZER_NOT_CONFIGURED", "UPSTREAM_REJECTED", "ANALYZER_UNAVAILABLE", "UPSTREAM_BUSY"):
        status = 503
    return error(status, code, FILE_MESSAGES.get(code, "분석하지 못했어요."))


@router.post("/inspect")
def inspect(req: InspectRequest):
    from pypdf import PdfReader
    from .engine import pdf_screen as E, pdf_vision as V
    try:
        path = checked_path(req.filePath, req.expectedSha256)
        if req.mime in image.FORMATS:
            return image.inspect_image(path, req.mime, req.expectedSha256)
        E.resolve_pdf(str(path), path.name, get_settings().upload_dir, max_bytes=E.MAX_BYTES)
        try:
            with path.open("rb") as stream:
                reader = PdfReader(stream)
                if reader.is_encrypted and not reader.decrypt(""):
                    raise E.AnalysisError("ENCRYPTED_PDF")
                total = len(reader.pages)
                if total > E.MAX_PAGES or total == 0:
                    raise E.AnalysisError("DOCUMENT_LIMIT" if total else "INVALID_PDF")
                texts, chars = [], 0
                for i in range(total):
                    t = (reader.pages[i].extract_text() or "").replace(CRLF, LF)
                    chars += len(t)
                    if chars > E.MAX_CHARS:
                        raise E.AnalysisError("DOCUMENT_LIMIT")     # 잘라서 일부만 분석하지 않는다
                    texts.append(t)
        except E.AnalysisError:
            raise
        except (OSError, ValueError, RuntimeError):
            raise E.AnalysisError("FILE_UNAVAILABLE") from None
        except Exception:
            raise E.AnalysisError("INVALID_PDF") from None
        V.check_document_annotations(path, total)          # 미적용 가림 주석 · 두 파서 쪽 수 대조
        ins = pdf.inspect(path, DOC_MAX_BYTES, DOC_MAX_PAGES)
    except E.AnalysisError as e:
        return engine_error(e.code)
    except pdf.DocError as e:
        return error(e.status, e.code, e.message)
    except ScreenError as e:
        return error(e.status, "FILE_UNAVAILABLE" if e.status in (403, 404) else "INVALID_PDF", e.message)
    pages = []
    for p, t in zip(ins.pages, texts):
        compact = len(E.compact(t))
        kind = "SCAN" if compact < 200 and (p.images > 0 or compact == 0) else "TEXT"
        pages.append({"page": p.page, "chars": compact, "images": p.images, "kind": kind})
    log.info("doc inspect pages=%d text=%d scan=%d", total, sum(x["kind"] == "TEXT" for x in pages), sum(x["kind"] == "SCAN" for x in pages))
    return {"sha256": ins.sha256, "sizeBytes": ins.size_bytes, "pageCount": total, "pages": pages}


class RenderRequest(BaseModel):
    filePath: str = Field(min_length=1, max_length=1000)
    expectedSha256: str | None = Field(default=None, max_length=64)
    page: int = Field(ge=1, le=10000)
    maxPx: int = Field(default=1600, ge=200, le=3200)
    mime: Literal['application/pdf', 'image/jpeg', 'image/png'] = 'application/pdf'


@router.post("/render")
def render(req: RenderRequest):
    try:
        if req.mime in image.FORMATS:
            path = image_path(req)
            jpeg = image.render_jpeg(path, req.mime, req.expectedSha256, req.maxPx)
        else:
            path = checked_path(req.filePath, req.expectedSha256)
            jpeg = pdf.render_jpeg(path, req.page, req.maxPx)
    except pdf.DocError as e:
        return error(e.status, e.code, e.message)
    except ScreenError as e:
        return error(e.status, "NOT_FOUND" if e.status == 404 else "INVALID_FILE", e.message)
    return Response(content=jpeg, media_type="image/jpeg", headers={"Cache-Control": "no-store"})


class UnitRequest(BaseModel):
    filePath: str = Field(min_length=1, max_length=1000)
    expectedSha256: str | None = Field(default=None, max_length=64)
    pages: list[dict] = Field(min_length=1, max_length=20)
    indicators: list[dict] = Field(min_length=1, max_length=100)
    siteName: str | None = None
    documentKind: str | None = None
    facts: dict | None = None
    framework: str | None = None
    mime: Literal['application/pdf', 'image/jpeg', 'image/png'] = 'application/pdf'
    ocrBlocks: list[dict] | None = Field(default=None, max_length=5000)


@router.post("/unit")
def unit(req: UnitRequest):
    from . import analyze, gms
    if req.documentKind in ("IBAT", "WWF_BRF"):
        return error(400, "MATERIAL_ANALYSIS_NOT_ALLOWED", "IBAT · WWF BRF 는 AI 분석으로 보내지 않아요.")
    from .engine import pdf_screen as E
    try:
        return analyze.run_unit(req.model_dump())
    except E.AnalysisError as e:
        return engine_error(e.code)
    except pdf.DocError as e:
        return error(e.status, e.code, e.message)
    except ScreenError as e:
        return error(e.status, "NOT_FOUND" if e.status == 404 else "INVALID_FILE", e.message)
    except gms.GmsError as e:
        status = 503 if e.code in ("ANALYZER_NOT_CONFIGURED", "UPSTREAM_REJECTED", "ANALYZER_UNAVAILABLE", "UPSTREAM_BUSY") else 502
        return error(status, e.code, "AI 분석을 하지 못했어요.")


class OcrCheckRequest(BaseModel):
    page: int = Field(ge=1)
    candidates: list[dict] = Field(max_length=300)
    blocks: list[dict] = Field(max_length=5000)
    indicators: list[dict] = Field(default_factory=list, max_length=100)
    framework: str | None = None
    displayOnly: bool = False


@router.post("/ocr-check")
def ocr_check(req: OcrCheckRequest):
    if req.displayOnly:
        from . import verify
        return {"results": verify.display_regions(req.candidates, req.blocks)}
    from . import analyze
    return {"results": analyze.ocr_check(req.page, req.candidates, req.blocks, req.indicators, req.framework or "")}


def image_path(req: RenderRequest) -> Path:
    if req.page != 1:
        raise pdf.DocError(404, "PAGE_NOT_FOUND", "이미지는 첫 쪽만 있어요.")
    return resolve_upload_path(req.filePath, get_settings().upload_dir)


@router.post("/ocr")
def ocr_page(req: RenderRequest):
    from .engine.pdf_ocr import AnalysisError, OcrRequest, extract_pdf_region
    from fastapi import HTTPException
    try:
        if req.mime in image.FORMATS:
            return image.recognize_image(image_path(req), req.mime, req.expectedSha256)
        path = checked_path(req.filePath, req.expectedSha256)
        return extract_pdf_region(OcrRequest(filePath=str(path), fileName=path.name,
            page=req.page, expectedSha256=req.expectedSha256), get_settings().upload_dir)
    except HTTPException:
        raise
    except pdf.DocError as e:
        return error(e.status, e.code, e.message)
    except ScreenError as e:
        return error(e.status, "FILE_UNAVAILABLE", e.message)
    except AnalysisError as e:
        return error(503, e.code, "글자 인식을 완료하지 못했어요.")
    except (ImportError, RuntimeError):
        return error(503, "OCR_UNAVAILABLE", "글자 인식 작업자가 준비되지 않았습니다.")
