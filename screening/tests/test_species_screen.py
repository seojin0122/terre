from pathlib import Path
from zipfile import ZipFile

import pytest
from fastapi.testclient import TestClient
from pypdf import PdfWriter

from app.config import Settings
from app.main import app
from app.species_screen import DOCX_CONTENT, SpeciesItem, find_mentions


CATALOG = [
    SpeciesItem(ktsn="K1", name="수달", grade="I"),
    SpeciesItem(ktsn="K2", name="삵", grade="II"),
    SpeciesItem(ktsn="K3", name="검은머리물떼새", grade="II"),
    SpeciesItem(ktsn="K4", name="물떼새", grade="II"),
]


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setattr("app.main.load_settings", lambda: Settings("rules", tmp_path))
    with TestClient(app) as test_client:
        yield test_client


def post(client, filename, catalog=CATALOG, **fields):
    return client.post("/species", json={"filePath": filename, "fileName": filename,
                       "species": [item.model_dump() for item in catalog], **fields})


def docx(path, content):
    with ZipFile(path, "w") as package:
        package.writestr("[Content_Types].xml", f"""
          <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
            <Override PartName="/word/document.xml" ContentType="{DOCX_CONTENT}"/>
          </Types>""")
        package.writestr("word/document.xml", content)


def test_rules_preserve_mentions_and_skip_embedded_names():
    found = find_mentions([
        ("p.1", "해수달팽이와 삵괭이밥을 조사했다."),
        ("p.2", "수달이 보이지 않았다. 수달은 문헌에 있다. 삵이 카메라에 찍혔다."),
        ("p.3", "검은머리물떼새와 물떼새류를 살폈다."),
    ], CATALOG)
    assert [(m.ktsn, m.page, m.count) for m in found] == [
        ("K1", "p.2", 2), ("K2", "p.2", 1), ("K3", "p.3", 1), ("K4", "p.3", 1)]
    assert "보이지 않았다" in found[0].quote


@pytest.mark.parametrize("coordinate", [
    "37.501234, 127.123456", "북위 37°30′12″", "X 953184 Y 1952045",
    "３７．５０００", "latitude 삼십칠도", "52S CF 12345 67890",
])
def test_coordinate_context_is_omitted(coordinate):
    mention, = find_mentions([("p.1", "수달을 확인했다. " + coordinate)], CATALOG)
    assert mention.quote is None


def test_real_pdf_endpoint_extracts_a_page_without_a_model(client, tmp_path):
    source = Path(__file__).parent / "fixtures" / "disclosure" / "synthetic-report.pdf"
    (tmp_path / "fixture.pdf").write_bytes(source.read_bytes())
    # Synthetic catalog values make the repository's existing Korean PDF an extraction fixture.
    response = post(client, "fixture.pdf", [SpeciesItem(ktsn="TEST", name="이사회", grade="I")])
    assert response.status_code == 200
    data = response.json()
    assert data["fileKind"] == "PDF" and data["units"] == 3
    assert any(m["ktsn"] == "TEST" and m["page"] == "p.1" for m in data["mentions"])


def test_docx_runs_and_table_cells_are_read_without_coordinates(client, tmp_path):
    docx(tmp_path / "fixture.docx", """
        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <w:body><w:p><w:r><w:t>수</w:t></w:r><w:r><w:t>달이 있었다</w:t></w:r></w:p>
          <w:tbl><w:tr><w:tc><w:p><w:r><w:t>삵은 37.1234 127.4567 부근</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
          </w:body></w:document>""")
    response = post(client, "fixture.docx")
    assert response.status_code == 200
    data = response.json()
    assert data["fileKind"] == "DOCX" and data["units"] == 2
    assert [(m["ktsn"], m["page"], m["quote"]) for m in data["mentions"]] == [
        ("K1", "단락 1-2", None), ("K2", "단락 1-2", None)]
    assert "37.1234" not in response.text


def test_empty_text_is_distinct_from_no_species_and_invalid_document(client, tmp_path):
    writer = PdfWriter()
    writer.add_blank_page(100, 100)
    writer.write(tmp_path / "blank.pdf")
    assert post(client, "blank.pdf").json()["warnings"] == ["NO_TEXT"]
    source = Path(__file__).parent / "fixtures" / "disclosure" / "synthetic-report.pdf"
    (tmp_path / "other.pdf").write_bytes(source.read_bytes())
    assert post(client, "other.pdf").json()["warnings"] == []
    assert post(client, "other.pdf").json()["mentions"] == []
    (tmp_path / "broken.pdf").write_bytes(b"%PDF-1.7 broken")
    assert post(client, "broken.pdf").status_code == 422
    assert post(client, "table.xlsx").status_code == 415
    assert post(client, "../outside.pdf").status_code == 404


def test_docx_dtd_and_oversized_xml_are_rejected(client, tmp_path, monkeypatch):
    docx(tmp_path / "entities.docx", '<!DOCTYPE x [<!ENTITY a "untrusted">]><x>&a;</x>')
    assert post(client, "entities.docx").status_code == 422
    monkeypatch.setattr("app.species_screen.MAX_XML_BYTES", 16)
    docx(tmp_path / "large.docx", "<document>" + " " * 32 + "</document>")
    assert post(client, "large.docx").status_code == 413
