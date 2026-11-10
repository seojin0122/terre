"""Synthetic, in-process HTTP checks; never calls GMS or an OCR model."""
from hashlib import sha256
from pathlib import Path

from fastapi.testclient import TestClient
from pypdf import PdfWriter
from pypdf.generic import DictionaryObject, NameObject, DecodedStreamObject

from app.main import app


def make_pdf(path: Path):
    writer = PdfWriter()
    page = writer.add_blank_page(width=300, height=400)
    font = DictionaryObject({NameObject("/Type"): NameObject("/Font"),
        NameObject("/Subtype"): NameObject("/Type1"), NameObject("/BaseFont"): NameObject("/Helvetica")})
    page[NameObject("/Resources")] = DictionaryObject({NameObject("/Font"): DictionaryObject({NameObject("/F1"): font})})
    stream = DecodedStreamObject()
    stream.set_data(b"BT /F1 10 Tf 10 300 Td (Synthetic governance policy report " + b"evidence " * 30 + b") Tj ET")
    page[NameObject("/Contents")] = stream
    with path.open("wb") as out:
        writer.write(out)
    return sha256(path.read_bytes()).hexdigest()


def test_inspect_and_render_are_under_new_namespace_and_keep_original_routes(monkeypatch, tmp_path):
    monkeypatch.setenv("UPLOAD_DIR", str(tmp_path))
    monkeypatch.setenv("LLM_PROVIDER", "rules")
    monkeypatch.delenv("LLM_API_KEY", raising=False)
    monkeypatch.delenv("GMS_KEY", raising=False)
    digest = make_pdf(tmp_path / "synthetic.pdf")
    with TestClient(app) as client:
        assert client.get("/health").status_code == 200
        r = client.post("/renewal-doc/inspect", json={"filePath": "synthetic.pdf", "expectedSha256": digest})
        assert r.status_code == 200, r.text
        assert r.json()["pageCount"] == 1
        assert r.json()["pages"][0]["kind"] == "TEXT"
        rendered = client.post("/renewal-doc/render", json={"filePath": "synthetic.pdf", "expectedSha256": digest, "page": 1})
        assert rendered.status_code == 200
        assert rendered.content.startswith(b"\xff\xd8")
        assert sha256((tmp_path / "synthetic.pdf").read_bytes()).hexdigest() == digest


def test_licensed_document_is_rejected_before_analyzer(monkeypatch, tmp_path):
    from app.renewal_docai import analyze
    monkeypatch.setenv("UPLOAD_DIR", str(tmp_path))
    monkeypatch.setattr(analyze, "run_unit", lambda *_: (_ for _ in ()).throw(AssertionError("must not analyze paid material")))
    with TestClient(app) as client:
        for kind in ["IBAT", "WWF_BRF"]:
            r = client.post("/renewal-doc/unit", json={"filePath": "never-read.pdf", "documentKind": kind,
                "pages": [{"page": 1}], "indicators": [{"id": 1}]})
            assert r.status_code == 400
            assert r.json()["code"] == "MATERIAL_ANALYSIS_NOT_ALLOWED"


def test_path_and_hash_errors_are_not_empty_success(monkeypatch, tmp_path):
    monkeypatch.setenv("UPLOAD_DIR", str(tmp_path))
    make_pdf(tmp_path / "synthetic.pdf")
    with TestClient(app) as client:
        r = client.post("/renewal-doc/inspect", json={"filePath": "../outside.pdf"})
        assert r.status_code == 403
        bad = client.post("/renewal-doc/inspect", json={"filePath": "synthetic.pdf", "expectedSha256": "0" * 64})
        assert bad.status_code != 200
        assert bad.json()["code"] == "SOURCE_CHANGED"


def test_analysis_flag_reuses_gms_but_explicit_false_wins(monkeypatch):
    from app.renewal_docai.analyze import analysis_enabled
    monkeypatch.delenv("DOC_ANALYSIS_ENABLED", raising=False)
    monkeypatch.setenv("LLM_PROVIDER", "rules")
    assert analysis_enabled() is False
    monkeypatch.setenv("LLM_PROVIDER", "api")
    assert analysis_enabled() is True
    monkeypatch.setenv("DOC_ANALYSIS_ENABLED", " ")
    assert analysis_enabled() is True
    monkeypatch.setenv("DOC_ANALYSIS_ENABLED", "false")
    assert analysis_enabled() is False
    monkeypatch.setenv("DOC_ANALYSIS_ENABLED", "true")
    assert analysis_enabled() is True
