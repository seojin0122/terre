"""Standalone image OCR and its orientation-matched source preview."""
from contextlib import contextmanager
from hashlib import file_digest
from io import BytesIO
from os import fstat
from pathlib import Path

from PIL import Image, ImageOps

from .pdf import DocError

FORMATS = {"image/jpeg": "JPEG", "image/png": "PNG"}
MAX_BYTES = 30 * 1024 * 1024
MAX_PIXELS = 25_000_000


def inspect_image(path: Path, mime: str, expected_sha: str | None):
    """이미지는 원본을 바꾸지 않고 방향·형식·지문·한도를 확인한 한 쪽 문서로 취급한다."""
    with upright_image(path, mime, expected_sha, 1600) as (_, sha):
        return {"sha256": sha, "sizeBytes": path.stat().st_size, "pageCount": 1,
                "pages": [{"page": 1, "chars": 0, "images": 1, "kind": "SCAN"}]}


@contextmanager
def upright_image(path: Path, mime: str, expected_sha: str | None, max_side: int):
    try:
        with path.open("rb") as stream:
            if fstat(stream.fileno()).st_size > MAX_BYTES:
                raise DocError(413, "IMAGE_LIMIT", "이미지 용량이 30MiB를 넘어요.")
            sha = file_digest(stream, "sha256").hexdigest()
            if expected_sha and sha != expected_sha:
                raise DocError(409, "SOURCE_CHANGED", "분석한 뒤 원본 파일이 바뀌었어요.")
            stream.seek(0)
            with Image.open(stream, formats=[FORMATS[mime]]) as original:
                if original.width * original.height > MAX_PIXELS:
                    raise DocError(413, "IMAGE_LIMIT", "이미지 해상도가 2,500만 픽셀을 넘어요.")
                # Resize before applying EXIF so large source pixels are not duplicated.
                original.thumbnail((max_side, max_side), Image.Resampling.LANCZOS)
                ImageOps.exif_transpose(original, in_place=True)
                with original.convert("RGBA") as rgba, rgba.getchannel("A") as alpha:
                    with Image.new("RGB", rgba.size, "white") as rgb:
                        rgb.paste(rgba, mask=alpha)
                        yield rgb, sha
    except (OSError, ValueError, Image.DecompressionBombError):
        raise DocError(422, "INVALID_IMAGE", "손상됐거나 형식이 다른 이미지예요.") from None


def render_jpeg(path: Path, mime: str, expected_sha: str | None, max_side: int) -> bytes:
    with upright_image(path, mime, expected_sha, max_side) as (rgb, _), BytesIO() as buffer:
        rgb.save(buffer, "JPEG", quality=88)
        return buffer.getvalue()


def recognize_image(path: Path, mime: str, expected_sha: str | None):
    from .engine.pdf_ocr import MAX_RENDER_SIDE, OcrResponse, recognize

    with upright_image(path, mime, expected_sha, MAX_RENDER_SIDE) as (rgb, sha):
        return OcrResponse(fileSha256=sha, page=1, source="OCR",
                           blocks=recognize(rgb, (0, 0, *rgb.size), rgb.size))
