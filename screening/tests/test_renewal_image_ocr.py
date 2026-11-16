"""Image and PDF routes use the same OCR engine; model predictions are deterministic here."""
from hashlib import sha256
from io import BytesIO
import json
from uuid import uuid4

from fastapi.testclient import TestClient
import httpx
from PIL import Image
import pytest

from app.main import app
from app.renewal_docai.engine import pdf_ocr
from renewal_ocr_worker import process_one
from test_pdf_ocr import text_pdf


def write_image(path, mime):
    if mime == "image/jpeg":
        with Image.new("RGB", (80, 120), "white") as image:
            exif = image.getexif()
            exif[274] = 6
            image.save(path, "JPEG", exif=exif)
    else:
        with Image.new("RGBA", (120, 80), (0, 0, 0, 0)) as image:
            image.save(path, "PNG")


@pytest.mark.parametrize("mime", ["image/jpeg", "image/png"])
def test_image_preview_and_ocr_share_upright_frame(monkeypatch, tmp_path, mime):
    monkeypatch.setenv("UPLOAD_DIR", str(tmp_path))
    path = tmp_path / "opaque"
    write_image(path, mime)

    def predict(image):
        assert image.size == (120, 80)
        assert image.getpixel((0, 0)) == (255, 255, 255)
        return [("방류수 8.1 mg/L", [(12, 16), (96, 16), (96, 24), (12, 24)], 0.98)]

    monkeypatch.setattr(pdf_ocr, "predict_lines", predict)
    digest = sha256(path.read_bytes()).hexdigest()
    req = {"filePath": path.name, "page": 1, "mime": mime, "expectedSha256": digest}
    with TestClient(app) as client:
        ocr = client.post("/renewal-doc/ocr", json=req)
        assert ocr.status_code == 200, ocr.text
        assert ocr.json() == {"fileSha256": digest, "page": 1, "source": "OCR", "blocks": [
            {"text": "방류수 8.1 mg/L", "region": [0.1, 0.2, 0.8, 0.3], "confidence": 0.98},
        ]}
        preview = client.post("/renewal-doc/render", json=req)
        assert preview.status_code == 200
        with Image.open(BytesIO(preview.content)) as shown:
            assert shown.format == "JPEG"
            assert shown.size == (120, 80)
        assert client.post("/renewal-doc/ocr", json={**req, "page": 2}).status_code == 404
        assert client.post("/renewal-doc/ocr", json={**req, "expectedSha256": "0" * 64}).json()["code"] == "SOURCE_CHANGED"
        swapped = "image/png" if mime == "image/jpeg" else "image/jpeg"
        assert client.post("/renewal-doc/ocr", json={**req, "mime": swapped}).json()["code"] == "INVALID_IMAGE"
    assert sha256(path.read_bytes()).hexdigest() == digest


def test_pull_worker_runs_image_ocr_and_preserves_native_and_scanned_pdf(monkeypatch, tmp_path):
    monkeypatch.setenv("UPLOAD_DIR", str(tmp_path))
    png = tmp_path / "scan.png"
    write_image(png, "image/png")
    native = tmp_path / "native.pdf"
    text_pdf(native)
    scan = tmp_path / "scan.pdf"
    with Image.new("RGB", (120, 80), "white") as raster:
        raster.save(scan, "PDF")
    recognized = []

    def predict(image):
        recognized.append(image.size)
        return [("조사 32.2 dB", [(3, 2), (36, 2), (36, 12), (3, 12)], 0.95)]

    monkeypatch.setattr(pdf_ocr, "predict_lines", predict)
    for path, mime in [(png, "image/png"), (native, "application/pdf"), (scan, "application/pdf")]:
        original = path.read_bytes()
        job = {"id": 17, "lease": str(uuid4()), "page": 1, "sha256": sha256(original).hexdigest(), "mime": mime}
        returned = []

        def route(request):
            if request.url.path.endswith("/claim"):
                assert request.headers["X-OCR-Images"] == "true"
                return httpx.Response(200, json=job)
            if request.url.path.endswith("/source"):
                assert request.headers["X-OCR-Lease"] == job["lease"]
                return httpx.Response(200, content=original, headers={"Content-Type": mime})
            returned.append(json.loads(request.content))
            return httpx.Response(200, json={"ok": True})

        with httpx.Client(transport=httpx.MockTransport(route)) as client:
            assert process_one(client, "https://test.invalid")
        result, = returned
        assert result["ok"]
        block, = result["blocks"]
        if path == native:
            assert "UPPER TEXT" in block["text"]
            assert block["region"] == [0, 0, 1, 1]
        else:
            assert block["text"] == "조사 32.2 dB"
            width, height = recognized[-1]
            assert block["region"] == [3 / width, 2 / height, 36 / width, 12 / height]
    assert len(recognized) == 2
