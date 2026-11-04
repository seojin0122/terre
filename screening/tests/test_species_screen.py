import unicodedata
from pathlib import Path
from zipfile import ZipFile

import pytest
from fastapi.testclient import TestClient
from pypdf import PdfReader, PdfWriter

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


@pytest.mark.parametrize(("text", "short_count"), [
    ("테스트종큰형을 확인했다.", 1),
    ("테스트종큰형을 확인했다. 테스트종은 별도로 나타났다.", 2),
])
def test_prefix_names_are_counted_independently_per_source(text, short_count):
    short = SpeciesItem(ktsn="SHORT", name="테스트종", grade="I")
    long = SpeciesItem(ktsn="LONG", name="테스트종큰형", grade="II")
    same_name = SpeciesItem(ktsn="OTHER", name=unicodedata.normalize("NFD", short.name), grade="II")
    found = find_mentions(
        [("p.1", text), ("p.2", "테스트종은 두번째 페이지에 있다.")],
        [short, long, same_name, short],
    )
    assert [(m.ktsn, m.page, m.count) for m in found] == [
        ("LONG", "p.1", 1), ("SHORT", "p.1", short_count), ("OTHER", "p.1", short_count),
        ("SHORT", "p.2", 1), ("OTHER", "p.2", 1),
    ]


@pytest.mark.parametrize("coordinate", [
    "37.501234, 127.123456", "북위 37°30′12″", "X 953184 Y 1952045",
    "３７．５０００", "latitude 삼십칠도", "52S CF 12345 67890",
    "geohash wydmdbbhhd", "wydmdbbhhd", "ｗｙｄｍｄｂｂｈｈｄ", "ｗｙｄ\u200bｍｄｂｂｈｈｄ", "CFGHJMPQ+RVX",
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


@pytest.mark.parametrize(("total", "expected_pages", "warnings"), [
    (101, ["p.1", "p.101"], []),
    (501, ["p.1"], ["PDF_PARTIAL:500"]),
])
def test_long_pdf_keeps_mentions_from_the_pages_actually_read(client, tmp_path, total, expected_pages, warnings):
    source = Path(__file__).parent / "fixtures" / "disclosure" / "synthetic-report.pdf"
    page = PdfReader(source).pages[0]
    writer = PdfWriter()
    writer.add_page(page)
    for _ in range(total - 2):
        writer.add_blank_page(100, 100)
    writer.add_page(page)
    writer.write(tmp_path / "long.pdf")
    response = post(client, "long.pdf", [SpeciesItem(ktsn="TEST", name="이사회", grade="I")])
    assert response.status_code == 200
    data = response.json()
    assert data["units"] == total and data["warnings"] == warnings
    assert [mention["page"] for mention in data["mentions"]] == expected_pages


def test_pdf_text_budget_keeps_complete_pages_and_reports_the_read_range(client, tmp_path, monkeypatch):
    source = Path(__file__).parent / "fixtures" / "disclosure" / "synthetic-report.pdf"
    page = PdfReader(source).pages[0]
    monkeypatch.setattr("app.pdf_screen.MAX_DOCUMENT_CHARS", len(page.extract_text()))
    writer = PdfWriter()
    writer.add_page(page)
    writer.add_page(page)
    writer.write(tmp_path / "bounded.pdf")
    data = post(client, "bounded.pdf", [SpeciesItem(ktsn="TEST", name="이사회", grade="I")]).json()
    assert data["units"] == 2 and data["warnings"] == ["PDF_PARTIAL:1"]
    assert [mention["page"] for mention in data["mentions"]] == ["p.1"]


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


def test_docx_table_rows_keep_reference_units_and_group_boundaries(client, tmp_path):
    docx(tmp_path / "table.docx", """
        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <w:body><w:tbl><w:tr>
            <w:tc><w:tcPr><w:gridSpan w:val="2"/></w:tcPr><w:p><w:r><w:t>수달</w:t></w:r></w:p>
              <w:p><w:r><w:t>""" + "가" * 2998 + """</w:t></w:r></w:p></w:tc>
            <w:tc><w:p><w:r><w:t>삵</w:t></w:r></w:p></w:tc>
          </w:tr></w:tbl>
          <w:p><w:r><w:t>검은머리물떼새</w:t></w:r></w:p></w:body>
        </w:document>""")
    response = post(client, "table.docx")
    assert response.status_code == 200
    data = response.json()
    assert data["units"] == 2
    assert [(m["ktsn"], m["page"], m["count"]) for m in data["mentions"]] == [
        ("K1", "단락 1", 1), ("K2", "단락 1", 1), ("K3", "단락 2", 1)]


def test_docx_vertical_merge_counts_the_cell_once_in_each_row(client, tmp_path):
    docx(tmp_path / "merged.docx", """
        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <w:body><w:tbl>
            <w:tr><w:tc><w:tcPr><w:vMerge w:val="restart"/></w:tcPr>
              <w:p><w:r><w:t>수달</w:t></w:r></w:p></w:tc></w:tr>
            <w:tr><w:tc><w:tcPr><w:vMerge/></w:tcPr><w:p/></w:tc></w:tr>
          </w:tbl></w:body>
        </w:document>""")
    data = post(client, "merged.docx").json()
    assert data["units"] == 2
    assert [(m["ktsn"], m["page"], m["count"]) for m in data["mentions"]] == [("K1", "단락 1-2", 2)]


def test_distinct_catalog_ids_count_toward_the_mention_limit(client, tmp_path):
    docx(tmp_path / "limit.docx", """
        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <w:body><w:p><w:r><w:t>수달</w:t></w:r></w:p></w:body>
        </w:document>""")
    catalog = [SpeciesItem(ktsn=f"K{i}", name="수달", grade="I") for i in range(2001)]
    accepted = post(client, "limit.docx", catalog[:2000])
    assert accepted.status_code == 200 and len(accepted.json()["mentions"]) == 2000
    refused = post(client, "limit.docx", catalog)
    assert refused.status_code == 413 and refused.json()["detail"] == "DOCUMENT_LIMIT"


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
