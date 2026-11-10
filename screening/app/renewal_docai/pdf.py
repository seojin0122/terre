"""PDF 열기 · 검사 · 쪽 목록 · 쪽 그림 · 글자 위치. PDFium(pypdfium2)은 스레드에 안전하지 않아 한 잠금 안에서만 쓴다."""
from __future__ import annotations

import hashlib
import io
import threading
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path

import pypdfium2 as pdfium
import pypdfium2.raw as pdfium_c

from .security import ScreenError

LOCK = threading.RLock()

# 글자가 이보다 적은 쪽은 스캔 쪽으로 본다(짧은 머리말만 있는 스캔 본문을 글자 쪽으로 오인하지 않게). 공백은 세지 않는다
SCAN_TEXT_CHARS = 200
FPDF_ANNOT_REDACT = 28


class DocError(ScreenError):
    """분석을 시작할 수 없는 파일 전체 문제. code 는 화면이 쉬운 말로 바꾼다"""

    def __init__(self, status: int, code: str, message: str):
        super().__init__(status, message)
        self.code = code


@dataclass
class PageInfo:
    page: int            # 원래 PDF 쪽 번호(1부터)
    chars: int           # 공백을 뺀 PDF 글자 수
    images: int          # 그림 객체 수
    kind: str            # TEXT | SCAN
    redaction: bool      # 적용되지 않은 가림 주석이 있음


@dataclass
class Inspection:
    sha256: str
    size_bytes: int
    page_count: int
    pages: list[PageInfo]


def sha256_of(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


@contextmanager
def open_pdf(path: Path):
    """PDF 를 연다. 암호 · 손상은 DocError. 호출하는 쪽이 LOCK 을 잡고 있어야 한다"""
    with open(path, "rb") as f:
        head = f.read(1024)
    if b"%PDF-" not in head:
        raise DocError(422, "INVALID_FILE", "PDF 파일이 아니에요.")
    try:
        doc = pdfium.PdfDocument(str(path))
    except pdfium.PdfiumError as e:
        if getattr(e, "err_code", None) == pdfium_c.FPDF_ERR_PASSWORD:
            raise DocError(422, "ENCRYPTED", "암호가 걸린 PDF 는 분석할 수 없어요.") from None
        raise DocError(422, "INVALID_FILE", "손상된 PDF 라 열 수 없어요.") from None
    try:
        yield doc
    finally:
        doc.close()


def _compact_len(text: str) -> int:
    return sum(1 for ch in text if not ch.isspace())


def _redaction(page) -> bool:
    n = pdfium_c.FPDFPage_GetAnnotCount(page.raw)
    for i in range(n):
        annot = pdfium_c.FPDFPage_GetAnnot(page.raw, i)
        if not annot:
            continue
        try:
            if pdfium_c.FPDFAnnot_GetSubtype(annot) == FPDF_ANNOT_REDACT:
                return True
        finally:
            pdfium_c.FPDFPage_CloseAnnot(annot)
    return False


def inspect(path: Path, max_bytes: int, max_pages: int) -> Inspection:
    size = path.stat().st_size
    if size > max_bytes:
        raise DocError(413, "TOO_LARGE", f"{max_bytes // (1024 * 1024)}MB 를 넘는 파일은 분석할 수 없어요.")
    digest = sha256_of(path)
    with LOCK, open_pdf(path) as doc:
        count = len(doc)
        if count == 0:
            raise DocError(422, "INVALID_FILE", "쪽이 없는 PDF 예요.")
        if count > max_pages:
            raise DocError(422, "TOO_MANY_PAGES", f"{max_pages}쪽을 넘는 문서는 분석할 수 없어요({count}쪽).")
        pages: list[PageInfo] = []
        for i in range(count):
            page = doc[i]
            try:
                tp = page.get_textpage()
                try:
                    chars = _compact_len(tp.get_text_range())
                finally:
                    tp.close()
                images = sum(1 for _ in page.get_objects(filter=(pdfium_c.FPDF_PAGEOBJ_IMAGE,), max_depth=3))
                red = _redaction(page)
            finally:
                page.close()
            pages.append(PageInfo(i + 1, chars, images, "TEXT" if chars >= SCAN_TEXT_CHARS else "SCAN", red))
    return Inspection(digest, size, count, pages)


def page_text(path: Path, page_no: int) -> str:
    with LOCK, open_pdf(path) as doc:
        page = doc[page_no - 1]
        try:
            tp = page.get_textpage()
            try:
                return tp.get_text_range()
            finally:
                tp.close()
        finally:
            page.close()


def render_jpeg(path: Path, page_no: int, max_px: int = 1600, quality: int = 85) -> bytes:
    """쪽 그림. 긴 변을 max_px 이하로 맞춘다"""
    with LOCK, open_pdf(path) as doc:
        if not 1 <= page_no <= len(doc):
            raise DocError(404, "PAGE_NOT_FOUND", "없는 쪽이에요.")
        page = doc[page_no - 1]
        try:
            w, h = page.get_size()
            scale = max_px / max(w, h)
            bitmap = page.render(scale=scale, may_draw_forms=True)
            try:
                img = bitmap.to_pil().convert("RGB")
            finally:
                bitmap.close()
        finally:
            page.close()
    buf = io.BytesIO()
    img.save(buf, "JPEG", quality=quality, optimize=True)
    return buf.getvalue()


def _norm_index(text: str) -> tuple[str, list[int]]:
    """공백을 하나로 줄인 글자열과, 줄인 글자마다 원래 글자 번호"""
    out, idx, prev_space = [], [], False
    for i, ch in enumerate(text):
        if ch.isspace():
            if prev_space or not out:
                continue
            out.append(" ")
            idx.append(i)
            prev_space = True
        else:
            out.append(ch)
            idx.append(i)
            prev_space = False
    return "".join(out), idx


def normalize(s: str) -> str:
    return _norm_index(s)[0].strip()


def locate(path: Path, page_no: int, quote: str) -> list[list[float]] | None:
    """글자 쪽에서 인용문을 찾아 줄 단위 박스를 돌려준다. 좌상단 기준 0~1 [왼, 위, 오, 아래]. 못 찾으면 None"""
    q = normalize(quote)
    if not q:
        return None
    with LOCK, open_pdf(path) as doc:
        page = doc[page_no - 1]
        try:
            w, h = page.get_size()
            tp = page.get_textpage()
            try:
                text = tp.get_text_range()
                norm, idx = _norm_index(text)
                pos = norm.find(q)
                if pos < 0:
                    return None
                boxes: list[list[float]] = []
                for k in range(pos, pos + len(q)):
                    ch = norm[k]
                    if ch == " ":
                        continue
                    left, bottom, right, top = tp.get_charbox(idx[k], loose=True)
                    box = [left / w, 1 - top / h, right / w, 1 - bottom / h]
                    # 같은 줄(세로가 겹치는) 글자는 한 박스로 합친다
                    if boxes and abs(boxes[-1][1] - box[1]) < 0.01 and box[0] >= boxes[-1][0] - 0.01:
                        b = boxes[-1]
                        boxes[-1] = [min(b[0], box[0]), min(b[1], box[1]), max(b[2], box[2]), max(b[3], box[3])]
                    else:
                        boxes.append(box)
                return [[round(max(0.0, min(1.0, v)), 4) for v in b] for b in boxes]
            finally:
                tp.close()
        finally:
            page.close()
