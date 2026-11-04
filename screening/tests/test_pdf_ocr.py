import hashlib
import io
from concurrent.futures import ThreadPoolExecutor
from contextlib import nullcontext
from threading import Barrier

import pypdfium2 as pdfium
import pytest
from fastapi.testclient import TestClient
from PIL import Image
from pypdfium2 import raw
from pypdf import PdfReader, PdfWriter
from pypdf.generic import ArrayObject, DecodedStreamObject, DictionaryObject, NameObject, NumberObject, TextStringObject

from app import pdf_ocr
from app.main import app
from app.pdf_vision import PDFIUM_LOCK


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


def test_species_suggestions_keep_ocr_text_and_only_use_clear_line_context(sample, monkeypatch):
    cases = [
        ("확인된 포유류: 삶, 수달; 주민의 삶의 질", "확인된 포유류: 삵, 수달; 주민의 삶의 질"),
        ("종명：수달 · 삶", "종명：수달 · 삵"),
        ("조사 결과 법정보호종 삶 1종이 확인됨", "조사 결과 법정보호종 삵 1종이 확인됨"),
        ("법정 보호종 수달, 삶 총 2종 확인", "법정 보호종 수달, 삵 총 2종 확인"),
        ("법정보호종 담비, 삶 총 2종 확인", "법정보호종 담비, 삵 총 2종 확인"),
        ("법정 보호종 :담비／삶1종", "법정 보호종 :담비／삵1종"),
        ("법정보호종:삶 1종 확인", "법정보호종:삵 1종 확인"),
        ("종명: 수달, 삶.", "종명: 수달, 삵."),
        ("포유류:삶／담비。", "포유류:삵／담비。"),
        ("포유류: 담비· 삶,", "포유류: 담비· 삵,"),
        ("포유류:삶,죽음", None),
        ("확인된 포유류: 삶, 죽음", None),
        ("관찰된포유류: 삶, 죽음", None),
        ("포유류: 수달, 삶, 죽음", None),
        ("종명: 수달, 설명: 사육 동물의 행동, 삶, 죽음을 조사함", None),
        ("종명: 수달 설명: 행동, 삶, 죽음을 조사함", None),
        ("종명: 수달, 비고(참고): 행동, 삶, 죽음", None),
        ("종명: 삶, 설명（추가 참고）: 행동, 삶, 죽음", "종명: 삵, 설명（추가 참고）: 행동, 삶, 죽음"),
        ("종명: 삶, 설명: 행동, 삶, 죽음", "종명: 삵, 설명: 행동, 삶, 죽음"),
        ("주민의 삶의 질과 수달의 서식 여건", None),
        ("삶은 조사 시기에 따라 달랐다", None),
        ("삶", None),
        ("수달, 삶", None),
        ("종명: 삶의 질", None),
        ("확인된 포유류:\n삶, 수달", None),
        ("포유류: 삵, 수달", None),
    ]
    monkeypatch.setattr(pdf_ocr, "predict_lines", lambda _: [
        (line, [(150, y), (450, y), (450, y + 20), (150, y + 20)], 0.95)
        for y, (line, _) in enumerate(cases, start=100)
    ])

    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample))

    assert response.status_code == 200
    data = response.json()
    assert data["page"] == 1 and data["source"] == "OCR"
    assert data["blocks"][0]["region"] == [0.05, 0.05, 0.15, 0.06]
    assert data["blocks"][0]["confidence"] == 0.95
    assert [(block["text"], block.get("suggestedText")) for block in data["blocks"]] == cases


def text_pdf(path, redact=False, raster_transform=None, hidden=False, wrap_raster=False):
    writer = PdfWriter(clone_from=path) if raster_transform else PdfWriter()
    page = writer.pages[0] if raster_transform else writer.add_blank_page(600, 400)
    name = NameObject
    resources = page["/Resources"]
    resources[name("/Font")] = DictionaryObject({
        name("/F1"): DictionaryObject({name("/Type"): name("/Font"), name("/Subtype"): name("/Type1"),
                                       name("/BaseFont"): name("/Helvetica")}),
    })
    contents = DecodedStreamObject()
    upper = b"BT /F1 20 Tf " + (b"3 Tr " if hidden else b"") + b"40 300 Td (UPPER TEXT) Tj"
    if raster_transform:
        image = page.get_contents().get_data()
        if wrap_raster:
            form = DecodedStreamObject()
            form.set_data(image)
            form.update({
                name("/Type"): name("/XObject"), name("/Subtype"): name("/Form"),
                name("/BBox"): ArrayObject(NumberObject(n) for n in (0, 0, 600, 400)),
                name("/Resources"): DictionaryObject({name("/XObject"): resources["/XObject"]}),
            })
            resources[name("/XObject")] = DictionaryObject({name("/LogoForm"): writer._add_object(form)})
            image = b"/LogoForm Do"
        contents.set_data(b"q " + raster_transform + b" cm\n" + image + b"\nQ\n" + upper + b" ET")
    else:
        contents.set_data(upper + b" 0 -220 Td (LOWER TEXT) Tj ET")
    page.replace_contents(contents)
    if redact:
        writer.add_annotation(0, DictionaryObject({
            name("/Type"): name("/Annot"), name("/Subtype"): name("/Redact"),
            name("/Rect"): ArrayObject(NumberObject(n) for n in (35, 290, 200, 320)),
        }))
    writer.write(path)


def text_pdf_with_annotation(path, subtype, flags=0):
    text_pdf(path)
    writer = PdfWriter(clone_from=path)
    page = writer.pages[0]
    name = NameObject
    appearance = DecodedStreamObject()
    appearance.set_data(b"BT /F1 16 Tf 10 12 Td (MEASURED 1234 mg/L) Tj ET")
    appearance.update({
        name("/Type"): name("/XObject"), name("/Subtype"): name("/Form"),
        name("/BBox"): ArrayObject(NumberObject(n) for n in (0, 0, 230, 40)),
        name("/Resources"): page["/Resources"],
    })
    annotation = DictionaryObject({
        name("/Type"): name("/Annot"), name("/Subtype"): name(subtype),
        name("/Rect"): ArrayObject(NumberObject(n) for n in (60, 155, 290, 195)),
        name("/F"): NumberObject(flags),
        name("/AP"): DictionaryObject({name("/N"): writer._add_object(appearance)}),
    })
    if subtype == "/Widget":
        annotation.update({name("/FT"): name("/Tx"), name("/T"): TextStringObject("measured"),
                           name("/V"): TextStringObject("MEASURED 1234 mg/L")})
    writer.add_annotation(0, annotation)
    if subtype == "/Widget":
        writer._root_object[name("/AcroForm")] = DictionaryObject({
            name("/Fields"): ArrayObject([page["/Annots"][-1]]), name("/DR"): page["/Resources"],
        })
    writer.write(path)


@pytest.mark.parametrize("subtype", ["/Stamp", "/FreeText", "/Watermark", "/Widget"])
def test_visible_annotation_includes_raster_and_native_text(sample, monkeypatch, subtype):
    text_pdf_with_annotation(sample, subtype)
    calls = []
    polygon = [(350, 1070), (1200, 1070), (1200, 1170), (350, 1170)]

    def lines(image):
        calls.append(image.size)
        if image.size == (3000, 2000):
            with image.crop((300, 1025, 1450, 1225)) as annotation:
                assert annotation.getextrema()[0][0] < 255
            coords = polygon
        else:
            assert image.getextrema()[0][0] < 255
            coords = [(x - 240, y - 1000) for x, y in polygon]
        return [("MEASURED 1234 mg/L", coords, 0.97)]

    monkeypatch.setattr(pdf_ocr, "predict_lines", lines)
    with TestClient(app) as client:
        whole = client.post("/ocr", json=request(sample))
        selected = client.post("/ocr", json=request(sample, region=[0.08, 0.5, 0.55, 0.65]))
        outside = client.post("/ocr", json=request(sample, region=[0, 0, 1, 0.3]))

    assert whole.status_code == selected.status_code == outside.status_code == 200
    assert whole.json()["source"] == "MIXED"
    assert whole.json()["blocks"][0]["text"].splitlines() == ["UPPER TEXT", "LOWER TEXT"]
    assert selected.json()["source"] == "OCR" and selected.json()["page"] == 1
    assert selected.json()["blocks"] == whole.json()["blocks"][1:] == [
        {"text": "MEASURED 1234 mg/L", "region": [350 / 3000, 0.535, 0.4, 0.585], "confidence": 0.97},
    ]
    assert outside.json()["source"] == "PDF_TEXT"
    assert [block["text"] for block in outside.json()["blocks"]] == ["UPPER TEXT"]
    assert len(calls) == 2


@pytest.mark.parametrize(("subtype", "flags"), [
    ("/Stamp", raw.FPDF_ANNOT_FLAG_HIDDEN), ("/Stamp", raw.FPDF_ANNOT_FLAG_NOVIEW),
    ("/Widget", raw.FPDF_ANNOT_FLAG_HIDDEN), ("/Widget", raw.FPDF_ANNOT_FLAG_NOVIEW),
    ("/Widget", raw.FPDF_ANNOT_FLAG_INVISIBLE),
])
def test_hidden_annotation_stays_out_of_ocr(sample, monkeypatch, flags, subtype):
    text_pdf_with_annotation(sample, subtype, flags)
    calls = []

    def lines(image):
        calls.append(image.size)
        assert image.getextrema() == ((255, 255),) * 3
        return []

    monkeypatch.setattr(pdf_ocr, "predict_lines", lines)
    with TestClient(app) as client:
        whole = client.post("/ocr", json=request(sample))
        selected = client.post("/ocr", json=request(sample, region=[0.08, 0.5, 0.55, 0.65]))

    assert whole.status_code == selected.status_code == 200
    assert whole.json()["source"] == "PDF_TEXT"
    assert whole.json()["blocks"][0]["text"].splitlines() == ["UPPER TEXT", "LOWER TEXT"]
    assert selected.json()["source"] == "OCR" and selected.json()["blocks"] == []
    assert len(calls) == 1


def test_widget_value_reaches_analysis_ocr_and_page_preview(sample, monkeypatch):
    from app import pdf_screen
    from app.config import Settings
    from app.pdf_models import Candidate, Extraction

    text_pdf_with_annotation(sample, "/Widget")
    writer = PdfWriter(clone_from=sample)
    page = writer.pages[0]
    contents = DecodedStreamObject()
    detail = b"BT /F1 8 Tf 320 380 Td " + b" 0 -12 Td ".join(
        b"(A visible native environmental survey header.) Tj" for _ in range(6)) + b" ET"
    contents.set_data(page.get_contents().get_data() + b"\n" + detail)
    page.replace_contents(contents)
    writer.write(sample)
    settings = Settings("api", sample.parent, "https://example.test/v1", "synthetic", "test")
    monkeypatch.setattr("app.main.load_settings", lambda: settings)

    def widget_ink(image):
        width, height = image.size
        with image.crop((width / 10, height * 0.5125, width * 29 / 60, height * 0.6125)) as widget:
            assert widget.getextrema()[0][0] < 200

    calls = []
    def extract(req, pages, settings, images, **kwargs):
        assert len(pdf_screen.compact(pages[0])) >= 200
        assert "1234" not in pages[0] and list(images) == [1]
        with Image.open(io.BytesIO(images[1])) as image:
            widget_ink(image)
        calls.append("analysis")
        return Extraction(candidates=[Candidate(indicatorId=1, page=1, quote="", valueText="Visible measurement",
            statementKind="UNCLEAR", period=None, scope=None, measurements=[], evidenceType="IMAGE",
            visualEvidence=[dict(page=1, observation="A filled measurement field is visible.",
                                 transcribedText="MEASURED 1234 mg/L")])])

    monkeypatch.setattr(pdf_screen, "responses_extract", extract)
    monkeypatch.setattr(pdf_ocr, "predict_lines", lambda _: pytest.fail("Sufficient native text invoked OCR"))
    body = request(sample)
    body.pop("page")
    body["indicators"] = [dict(id=1, framework="TEST", code="WATER", name="Water survey",
                               requirements="measured water", inputType="file", siteScoped=False)]
    with TestClient(app) as client:
        analysis = client.post("/screen", json=body)
        preview = client.post("/screen/page", json=request(sample))
        monkeypatch.setattr(pdf_ocr, "predict_lines", lambda _: [
            ("MEASURED 1234 mg/L", [(350, 1070), (1200, 1070), (1200, 1170), (350, 1170)], 0.97)])
        ocr = client.post("/ocr", json=request(sample))

    assert analysis.status_code == 200 and analysis.json()["status"] == "SUCCEEDED"
    assert calls == ["analysis"]
    assert analysis.json()["candidates"][0]["visualEvidence"][0]["transcribedText"] == "MEASURED 1234 mg/L"
    assert preview.status_code == 200
    with Image.open(io.BytesIO(preview.content)) as image:
        widget_ink(image)
    assert ocr.status_code == 200 and ocr.json()["source"] == "MIXED"
    assert ocr.json()["blocks"][-1]["text"] == "MEASURED 1234 mg/L"


@pytest.mark.parametrize("route", ["/ocr", "/screen/page"])
@pytest.mark.parametrize("failure", [None, "initialize", "convert"])
def test_form_environment_closes_inside_shared_lock_and_retry_succeeds(sample, monkeypatch, route, failure):
    text_pdf_with_annotation(sample, "/Widget")
    initialize = pdfium.PdfDocument.init_forms
    close = raw.FPDFDOC_ExitFormFillEnvironment
    events = []

    def initialized(document):
        assert PDFIUM_LOCK.locked()
        result = initialize(document)
        assert document.formenv is not None
        events.append("initialize")
        return result

    def closed(handle):
        assert PDFIUM_LOCK.locked()
        events.append("close")
        close(handle)

    def lines(image):
        assert events[-1] == "close" and not PDFIUM_LOCK.locked()
        return ocr_line(image)

    monkeypatch.setattr(pdf_ocr, "predict_lines", lines)
    monkeypatch.setattr(pdfium.PdfDocument, "init_forms", initialized)
    monkeypatch.setattr(raw, "FPDFDOC_ExitFormFillEnvironment", closed)
    with TestClient(app) as client:
        with monkeypatch.context() as changes:
            def fail(document):
                if failure == "initialize":
                    initialized(document)
                raise pdfium.PdfiumError("synthetic form failure")
            if failure == "initialize":
                changes.setattr(pdfium.PdfDocument, "init_forms", fail)
            elif failure == "convert":
                changes.setattr(pdfium.PdfBitmap, "to_pil", fail)
            first = client.post(route, json=request(sample))
        assert first.status_code == (422 if failure else 200)
        assert events == ["initialize", "close"] and not PDFIUM_LOCK.locked()
        retry = client.post(route, json=request(sample))

    assert retry.status_code == 200
    assert events == ["initialize", "close", "initialize", "close"] and not PDFIUM_LOCK.locked()


@pytest.fixture
def bitmap_destroys(monkeypatch):
    calls = []
    destroy = raw.FPDFBitmap_Destroy

    def record(handle):
        calls.append(PDFIUM_LOCK.locked())
        destroy(handle)

    monkeypatch.setattr(raw, "FPDFBitmap_Destroy", record)
    return calls


def ocr_line(_):
    return [("OCR BODY", [(150, 900), (750, 900), (750, 950), (150, 950)], 0.97)]


@pytest.mark.parametrize("source", ["PDF_TEXT", "OCR", "MIXED"])
def test_bitmap_destroy_uses_shared_lock(sample, monkeypatch, bitmap_destroys, source):
    if source != "OCR":
        text_pdf(sample, raster_transform=b"1 0 0 .65 0 0" if source == "MIXED" else None)

    def lines(image):
        assert source != "PDF_TEXT" and not PDFIUM_LOCK.locked()
        return ocr_line(image)

    monkeypatch.setattr(pdf_ocr, "predict_lines", lines)
    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample))

    assert response.status_code == 200 and response.json()["source"] == source
    assert bitmap_destroys == [True]
    assert not PDFIUM_LOCK.locked()


@pytest.mark.parametrize(("error", "status"), [
    ("INVALID_PDF", 422), ("OCR_UNAVAILABLE", 503), ("OCR_FAILED", 503), ("OCR_BUSY", 503),
])
def test_bitmap_destroy_and_retry_after_failure(sample, monkeypatch, bitmap_destroys, error, status):
    monkeypatch.setattr(pdf_ocr, "predict_lines", ocr_line)

    def fail(_):
        if error == "INVALID_PDF":
            raise pdfium.PdfiumError("synthetic conversion failure")
        if error == "OCR_UNAVAILABLE":
            raise ImportError("synthetic runtime failure")
        raise RuntimeError("synthetic inference failure")

    with TestClient(app) as client:
        with monkeypatch.context() as patch:
            if error == "INVALID_PDF":
                patch.setattr(pdfium.PdfBitmap, "to_pil", fail)
            elif error != "OCR_BUSY":
                patch.setattr(pdf_ocr, "predict_lines", fail)
            with pdf_ocr._OCR_LOCK if error == "OCR_BUSY" else nullcontext():
                failed = client.post("/ocr", json=request(sample))
        assert failed.status_code == status and failed.json() == {"detail": error}
        assert bitmap_destroys == [True] and not PDFIUM_LOCK.locked()
        retry = client.post("/ocr", json=request(sample))

    assert retry.status_code == 200 and retry.json()["blocks"][0]["text"] == "OCR BODY"
    assert bitmap_destroys == [True, True] and not PDFIUM_LOCK.locked()


def test_ocr_and_preview_share_bitmap_lock(sample, monkeypatch, bitmap_destroys):
    monkeypatch.setattr(pdf_ocr, "predict_lines", ocr_line)
    original = sample.read_bytes()
    digest = hashlib.sha256(original).hexdigest()
    start = Barrier(2)

    with TestClient(app) as client, ThreadPoolExecutor(max_workers=2) as pool:
        def concurrent_post(route):
            start.wait(timeout=5)
            return client.post(route, json=request(sample, expectedSha256=digest))

        sequential_ocr = client.post("/ocr", json=request(sample, expectedSha256=digest))
        sequential_preview = client.post("/screen/page", json=request(sample, expectedSha256=digest))
        ocr = pool.submit(concurrent_post, "/ocr")
        preview = pool.submit(concurrent_post, "/screen/page")
        concurrent_ocr = ocr.result(timeout=10)
        concurrent_preview = preview.result(timeout=10)

    assert concurrent_ocr.status_code == sequential_ocr.status_code == 200
    assert concurrent_ocr.json() == sequential_ocr.json()
    assert concurrent_ocr.json()["fileSha256"] == digest
    assert concurrent_ocr.json()["blocks"][0]["region"] == [0.05, 0.45, 0.25, 0.475]
    assert concurrent_preview.status_code == sequential_preview.status_code == 200
    assert concurrent_preview.content == sequential_preview.content
    assert bitmap_destroys == [True] * 4 and not PDFIUM_LOCK.locked()
    assert sample.read_bytes() == original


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


@pytest.mark.parametrize("split", [False, True])
def test_whole_mixed_page_reads_scan_even_with_native_header(sample, monkeypatch, split):
    text_pdf(sample, raster_transform=b"1 0 0 .65 0 0")
    calls = []

    def lines(image):
        calls.append(image.size)
        with image.crop((200, 380, 1000, 510)) as header:
            assert header.getextrema()[0][0] < 255
        if split:
            header = [
                ("TEXT", [(505, 428), (830, 428), (830, 505), (505, 505)], 0.97),
                ("UPPER", [(205, 428), (525, 428), (525, 505), (205, 505)], 0.97),
            ]
        else:
            header = [("UPPER   TEXT", [(200, 415), (840, 415), (840, 511), (200, 511)], 0.97)]
        return header + [
            ("UPPER TEXT", [(150, 800), (750, 800), (750, 850), (150, 850)], 0.97),
            ("종명: 삶.", [(150, 900), (750, 900), (750, 950), (150, 950)], 0.97),
        ]

    monkeypatch.setattr(pdf_ocr, "predict_lines", lines)
    with TestClient(app) as client:
        whole = client.post("/ocr", json=request(sample))
        header = client.post("/ocr", json=request(sample, region=[0, 0, 1, 0.3]))

    assert calls == [(3000, 2000)]
    assert whole.status_code == header.status_code == 200
    assert whole.json()["source"] == "MIXED"
    assert whole.json()["blocks"] == [
        {"text": "UPPER TEXT", "region": [0, 0, 1, 1], "confidence": None},
        {"text": "UPPER TEXT", "region": [0.05, 0.4, 0.25, 0.425], "confidence": 0.97},
        {"text": "종명: 삶.", "region": [0.05, 0.45, 0.25, 0.475], "confidence": 0.97,
         "suggestedText": "종명: 삵."},
    ]
    assert header.json()["source"] == "PDF_TEXT"
    assert header.json()["blocks"] == [
        {"text": "UPPER TEXT", "region": [0, 0, 1, 0.3], "confidence": None},
    ]


def test_conflicting_hidden_text_leaves_scanned_content_visible(sample, monkeypatch):
    with Image.new("RGB", (600, 400), "white") as image:
        image.paste("black", (50, 90, 120, 99))
        image.save(sample, "PDF", resolution=72)
    text_pdf(sample, raster_transform=b"1 0 0 1 0 0", hidden=True)

    def lines(image):
        assert image.getpixel((300, 470)) == (0, 0, 0)
        return [("SCAN 1234", [(208, 428), (826, 428), (826, 501), (208, 501)], 0.97)]

    monkeypatch.setattr(pdf_ocr, "predict_lines", lines)
    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample))

    assert response.status_code == 200
    assert response.json()["source"] == "MIXED"
    assert [block["text"] for block in response.json()["blocks"]] == ["UPPER TEXT", "SCAN 1234"]


def test_dedup_keeps_ocr_suggestion_on_matching_pdf_text(sample, monkeypatch):
    text_pdf(sample, raster_transform=b"1 0 0 1 0 0", hidden=True)
    writer = PdfWriter(clone_from=sample)
    page = writer.pages[0]
    stream = DecodedStreamObject()
    stream.set_data(page.get_contents().get_data().replace(b"(UPPER TEXT)", b"(ABCDE)"))
    page.replace_contents(stream)
    cmap = DecodedStreamObject()
    cmap.set_data(
        b"/CIDInit /ProcSet findresource begin 12 dict begin begincmap /CMapName /Synth def "
        b"/CMapType 2 def 1 begincodespacerange <00> <FF> endcodespacerange 5 beginbfchar "
        b"<41> <C885> <42> <BA85> <43> <003A> <44> <0020> <45> <C0B6> endbfchar "
        b"endcmap CMapName currentdict /CMap defineresource pop end end"
    )
    page["/Resources"]["/Font"]["/F1"][NameObject("/ToUnicode")] = writer._add_object(cmap)
    writer.write(sample)
    monkeypatch.setattr(pdf_ocr, "predict_lines", lambda _: [
        ("종명: 삶", [(202, 424), (560, 424), (560, 504), (202, 504)], 0.97),
    ])

    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample))

    assert response.status_code == 200
    assert response.json()["source"] == "MIXED"
    assert [(b["text"], b.get("suggestedText")) for b in response.json()["blocks"]] == [
        ("종명: 삶", None), ("종명: 삶", "종명: 삵"),
    ]


@pytest.mark.parametrize("wrap_raster", [False, True])
def test_native_text_with_one_small_logo_does_not_need_ocr(sample, monkeypatch, wrap_raster):
    with Image.new("RGB", (600, 400), "navy") as image:
        image.save(sample, "PDF", resolution=72)
    text_pdf(sample, raster_transform=b".0667 0 0 .1 0 0", wrap_raster=wrap_raster)
    monkeypatch.setattr(pdf_ocr, "predict_lines", lambda _: pytest.fail("Small logo invoked OCR"))
    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample))

    assert response.status_code == 200
    assert response.json()["source"] == "PDF_TEXT"
    assert [block["text"] for block in response.json()["blocks"]] == ["UPPER TEXT"]


@pytest.mark.parametrize(("fields", "status", "code"), [
    ({"page": 2}, 404, "PAGE_NOT_FOUND"),
    ({"filePath": "../outside.pdf"}, 404, "FILE_UNAVAILABLE"),
    ({"expectedSha256": "0" * 64}, 404, "FILE_UNAVAILABLE"),
    ({"region": [0.7, 0, 0.3, 1]}, 422, None),
    ({"region": [0, 0, 2, 1]}, 422, None),
])
def test_invalid_request_never_reaches_ocr(sample, monkeypatch, fields, status, code):
    monkeypatch.setattr(pdf_ocr, "predict_lines", lambda _: pytest.fail("Invalid request invoked OCR"))
    if code == "PAGE_NOT_FOUND":
        monkeypatch.setattr(pdf_ocr, "file_digest", lambda *_: pytest.fail("Missing page hashed the PDF"))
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


@pytest.mark.parametrize("cover_text", [False, True])
def test_black_rectangle_blocks_covered_text_only_when_drawn_over_it(sample, monkeypatch, cover_text):
    text_pdf(sample)
    writer = PdfWriter(clone_from=sample)
    page = writer.pages[0]
    original = page.get_contents().get_data()
    rect = b"q 2 0 0 1 0 0 cm 0 g 17.5 288 100 40 re f Q"
    stream = DecodedStreamObject()
    stream.set_data(b"\n".join((original, rect) if cover_text else (rect, original)))
    page.replace_contents(stream)
    writer.write(sample)
    monkeypatch.setattr(pdf_ocr, "predict_lines", lambda _: pytest.fail("Native text invoked OCR"))

    with TestClient(app) as client:
        upper = client.post("/ocr", json=request(sample, region=[0, 0, 1, 0.5]))
        lower = client.post("/ocr", json=request(sample, region=[0, 0.5, 1, 1]))

    if cover_text:
        assert upper.status_code == 422
        assert upper.json() == {"detail": "UNAPPLIED_REDACTION"}
    else:
        assert upper.status_code == 200
        assert upper.json()["blocks"][0]["text"] == "UPPER TEXT"
    assert lower.status_code == 200
    assert lower.json()["blocks"][0]["text"] == "LOWER TEXT"


def test_unavailable_runtime_only_affects_ocr(sample, monkeypatch):
    def unavailable(_):
        raise ImportError("Local diagnostic")

    monkeypatch.setattr(pdf_ocr, "predict_lines", unavailable)
    with TestClient(app) as client:
        response = client.post("/ocr", json=request(sample))
        assert client.get("/health").json() == {"status": "ok"}
    assert response.status_code == 503
    assert response.json() == {"detail": "OCR_UNAVAILABLE"}
