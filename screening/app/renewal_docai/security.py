"""File access checks: allowed folder, size, extension + magic bytes, zip bomb guard."""
from __future__ import annotations

import os
import zipfile
from pathlib import Path


class ScreenError(Exception):
    """An error that maps to an HTTP status with a Korean message for the user."""

    def __init__(self, status: int, message: str):
        super().__init__(message)
        self.status = status
        self.message = message


ALLOWED_EXT = {".csv": "CSV", ".xlsx": "XLSX", ".pdf": "PDF", ".docx": "DOCX"}
ZIP_MAX_ENTRIES = 5000
ZIP_MAX_UNCOMPRESSED = 300 * 1024 * 1024  # 300MB after unzip
UNSUPPORTED_MSG = "지원하지 않는 파일 형식이에요. CSV, XLSX, PDF, DOCX만 읽을 수 있어요."


def _norm(p: str) -> str:
    return os.path.normcase(os.path.normpath(p))


def resolve_upload_path(file_path: str, base_dir: Path) -> Path:
    """Resolve `file_path` and make sure it stays inside `base_dir` (no path traversal)."""
    if "\x00" in file_path:
        raise ScreenError(400, "파일 경로가 올바르지 않아요.")
    if file_path.startswith(("\\\\", "//")):  # UNC / network paths: never touch the network
        raise ScreenError(403, "허용된 업로드 폴더 밖의 파일은 읽을 수 없어요.")
    base = base_dir.resolve()
    raw = Path(file_path)
    if not raw.is_absolute():
        raw = base / raw  # relative paths are relative to UPLOAD_DIR
    # 1st check on the plain text of the path (before touching the disk), 2nd after resolving symlinks
    if not _inside(base, Path(os.path.abspath(raw))):
        raise ScreenError(403, "허용된 업로드 폴더 밖의 파일은 읽을 수 없어요.")
    try:
        target = raw.resolve(strict=True)
    except FileNotFoundError:
        raise ScreenError(404, "파일을 찾을 수 없어요.") from None
    except (OSError, RuntimeError):
        raise ScreenError(400, "파일 경로가 올바르지 않아요.") from None
    if not _inside(base, target):
        raise ScreenError(403, "허용된 업로드 폴더 밖의 파일은 읽을 수 없어요.")
    if not target.is_file():
        raise ScreenError(404, "파일을 찾을 수 없어요.")
    return target


def _inside(base: Path, target: Path) -> bool:
    b, t = _norm(str(base)), _norm(str(target))
    try:
        return t != b and os.path.commonpath([b, t]) == b
    except ValueError:  # different drives
        return False


def check_size(path: Path, max_bytes: int) -> int:
    size = path.stat().st_size
    if size > max_bytes:
        raise ScreenError(413, f"파일이 너무 커요. {max_bytes // (1024 * 1024)}MB 이하만 읽을 수 있어요.")
    if size == 0:
        raise ScreenError(422, "빈 파일이에요.")
    return size


def pick_extension(path: Path, file_name: str) -> str:
    ext = path.suffix.lower()
    if not ext:
        ext = Path(file_name).suffix.lower()
    return ext


def detect_type(path: Path, file_name: str) -> str:
    """Return CSV | XLSX | PDF | DOCX after checking the extension and the magic bytes."""
    ext = pick_extension(path, file_name)
    kind = ALLOWED_EXT.get(ext)
    if kind is None:
        raise ScreenError(415, UNSUPPORTED_MSG)
    with open(path, "rb") as fh:
        head = fh.read(65536)

    if kind == "PDF":
        if not head.startswith(b"%PDF"):
            raise ScreenError(415, "확장자는 PDF인데 내용이 PDF가 아니에요.")
        return kind

    if kind in ("XLSX", "DOCX"):
        if not head.startswith(b"PK\x03\x04"):
            raise ScreenError(415, f"확장자는 {kind}인데 내용이 {kind}가 아니에요.")
        _check_office_zip(path, "xl/" if kind == "XLSX" else "word/", kind)
        return kind

    # CSV: plain text only
    if head.startswith(b"PK") or head.startswith(b"%PDF") or b"\x00" in head:
        raise ScreenError(415, "확장자는 CSV인데 내용이 텍스트 표가 아니에요.")
    return kind


def _check_office_zip(path: Path, required_prefix: str, kind: str) -> None:
    try:
        with zipfile.ZipFile(path) as zf:
            infos = zf.infolist()
    except zipfile.BadZipFile:
        raise ScreenError(415, f"{kind} 파일이 손상됐거나 형식이 달라요.") from None
    names = {i.filename for i in infos}
    if "[Content_Types].xml" not in names or not any(n.startswith(required_prefix) for n in names):
        raise ScreenError(415, f"확장자는 {kind}인데 내용이 {kind}가 아니에요.")
    if len(infos) > ZIP_MAX_ENTRIES or sum(i.file_size for i in infos) > ZIP_MAX_UNCOMPRESSED:
        raise ScreenError(413, "압축을 풀면 너무 커지는 파일이에요.")
