import hashlib

import pytest
from fastapi.testclient import TestClient
from PIL import Image
from pypdf import PdfReader, PdfWriter
from pypdf.generic import ArrayObject, DecodedStreamObject, DictionaryObject, NameObject, NumberObject

from app import pdf_ocr
from app.main import app


@pytest.fixture
def sample(tmp_path, monkeypatch):
    monkeypatch.setenv("UPLOAD_DIR", str(tmp_path))
    path = tmp_path / "sample.pdf"
    with Image.new("RGB", (600, 400), "white") as image:
        image.save(path, "PDF", resolution=72)
    return path


def request(path, **fields):
    return {"filePath": path.name, "fileName": path.name, "page": 1, **fields}


def test_scan_returns_full_page_coordinates_and_original_page(sample, monkeypatch):
    writer = PdfWriter()
    writer.add_blank_page(600, 400)
    writer.add_page(PdfReader(sample).pages[0])
    writer.write(sample)

    def lines(image):
        assert image.size == (1500, 1000)
        return [("실측 7.7 mg/L", [(150, 100), (750, 100), (750, 200), (150, 200)], 0.97)]

    monkeypatch.setattr(pdf_ocr, "predict_lines", lines)
    digest = hashlib.sha256(sample.read_bytes()).hexdigest()
    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample, page=2, region=[0.25, 0.25, 0.75, 0.75],
                                                    expectedSha256=digest))
    assert response.status_code == 200
    assert response.headers["cache-control"] == "no-store"
    assert response.json() == {
        "page": 2, "fileSha256": digest, "source": "OCR",
        "blocks": [{"text": "실측 7.7 mg/L", "region": [0.3, 0.3, 0.5, 0.35], "confidence": 0.97}],
    }


def text_pdf(path, redact=False):
    writer = PdfWriter()
    page = writer.add_blank_page(600, 400)
    name = NameObject
    page[name("/Resources")] = DictionaryObject({name("/Font"): DictionaryObject({
        name("/F1"): DictionaryObject({name("/Type"): name("/Font"), name("/Subtype"): name("/Type1"),
                                       name("/BaseFont"): name("/Helvetica")}),
    })})
    contents = DecodedStreamObject()
    contents.set_data(b"BT /F1 20 Tf 40 300 Td (UPPER TEXT) Tj 0 -220 Td (LOWER TEXT) Tj ET")
    page[name("/Contents")] = writer._add_object(contents)
    if redact:
        writer.add_annotation(0, DictionaryObject({
            name("/Type"): name("/Annot"), name("/Subtype"): name("/Redact"),
            name("/Rect"): ArrayObject(NumberObject(n) for n in (35, 290, 200, 320)),
        }))
    writer.write(path)


def test_native_region_bypasses_paddle_and_existing_species_still_reads_text(sample, monkeypatch):
    text_pdf(sample)
    monkeypatch.setattr(pdf_ocr, "predict_lines", lambda _: pytest.fail("Native text invoked OCR"))
    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample, region=[0, 0, 1, 0.5]))
        species = client.post("/species", json={
            "filePath": sample.name, "fileName": sample.name,
            "species": [{"ktsn": "TEST", "name": "LOWER TEXT", "grade": "I"}],
        })
    assert response.status_code == 200
    assert response.json()["source"] == "PDF_TEXT"
    assert response.json()["blocks"] == [
        {"text": "UPPER TEXT", "region": [0, 0, 1, 0.5], "confidence": None},
    ]
    assert species.status_code == 200
    assert species.json()["mentions"][0]["page"] == "p.1"


@pytest.mark.parametrize(("fields", "status", "code"), [
    ({"page": 2}, 404, "PAGE_NOT_FOUND"),
    ({"filePath": "../outside.pdf"}, 404, "FILE_UNAVAILABLE"),
    ({"expectedSha256": "0" * 64}, 404, "FILE_UNAVAILABLE"),
    ({"region": [0.7, 0, 0.3, 1]}, 422, None),
    ({"region": [0, 0, 2, 1]}, 422, None),
])
def test_invalid_request_never_reaches_ocr(sample, monkeypatch, fields, status, code):
    monkeypatch.setattr(pdf_ocr, "predict_lines", lambda _: pytest.fail("Invalid request invoked OCR"))
    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample, **fields))
    assert response.status_code == status
    if code:
        assert response.json() == {"detail": code}


def test_unapplied_redaction_is_rejected_before_text_is_read(sample, monkeypatch):
    text_pdf(sample, redact=True)
    monkeypatch.setattr(pdf_ocr, "predict_lines", lambda _: pytest.fail("Redaction invoked OCR"))
    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample))
    assert response.status_code == 422
    assert response.json() == {"detail": "UNAPPLIED_REDACTION"}


def test_unavailable_runtime_only_affects_ocr(sample, monkeypatch):
    def unavailable(_):
        raise ImportError("Local diagnostic")

    monkeypatch.setattr(pdf_ocr, "predict_lines", unavailable)
    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample))
        assert client.get("/health").json() == {"status": "ok"}
    assert response.status_code == 503
    assert response.json() == {"detail": "OCR_UNAVAILABLE"}
