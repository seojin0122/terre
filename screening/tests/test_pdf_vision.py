"""실제 PDFium 렌더링과 가짜 응답으로 사진/텍스트의 경계를 확인한다."""
import base64
import io
import json
from dataclasses import replace

import pytest
from PIL import Image, ImageDraw
from fastapi.testclient import TestClient
from app import pdf_screen as engine
from app.config import Settings
from app.main import app
from app.pdf_models import Candidate, Extraction, Indicator, ScreenRequest
from app.pdf_vision import images_for_pdf


@pytest.fixture
def fixture(tmp_path, monkeypatch):
    image=Image.new("RGB",(850,600),"white")
    draw=ImageDraw.Draw(image)
    draw.text((30,25),"SYNTHETIC ONLY - Wetland treatment proposal, date/site unverified",fill="black")
    draw.rectangle((70,160,260,430),outline="blue",width=5)
    draw.text((95,210),"Tank",fill="black")
    draw.line((260,300,430,300),fill="blue",width=8)
    draw.rectangle((430,250,780,430),fill="#c8e6c9",outline="green",width=5)
    draw.text((460,300),"Plants / treatment bed",fill="black")
    path=tmp_path/"photo.pdf"
    image.save(path,"PDF",resolution=100)
    image.close()
    from app.pdf_ocr import OcrResponse
    monkeypatch.setattr("app.pdf_ocr.extract_pdf_region", lambda request, root:
                        OcrResponse(fileSha256="0" * 64, page=request.page, source="OCR", blocks=[]))
    settings=Settings("api",tmp_path,"https://gms.ssafy.io/gmsapi/api.openai.com/v1","fixture-key","gpt-6-luna")
    indicator=Indicator(id=71,framework="TEST",code="A",name="Wetland treatment",requirements="implementation evidence",inputType="file",siteScoped=True)
    return settings,ScreenRequest(filePath="photo.pdf",fileName="photo.pdf",indicators=[indicator])


def visual(**changes):
    data=dict(indicatorId=71,page=1,quote="",valueText="Treatment bed is visible.",statementKind="DOCUMENTED",
              period=None,scope=None,measurements=[],evidenceType="IMAGE",
              visualEvidence=[dict(page=1,observation="Tank connected to planted bed.",transcribedText=None)])
    data.update(changes)
    return Candidate(**data)


def test_image_only_pdf_is_rendered_and_analyzed(fixture,monkeypatch):
    settings,req=fixture
    images=images_for_pdf(settings.upload_dir/"photo.pdf")
    assert list(images)==[1] and images[1].startswith(b"\xff\xd8")
    assert max(Image.open(io.BytesIO(images[1])).size)<=1600
    assert not any(engine.read_pages(req,settings.upload_dir))
    monkeypatch.setattr(engine,"responses_extract",lambda req,pages,settings,images,**kwargs: Extraction(candidates=[visual()]))
    result=engine.screen_pdf(req,settings)
    assert result.status=="SUCCEEDED"
    c=result.candidates[0]
    assert c.quote=="" and c.statementKind=="UNCLEAR" and c.measurements==[]
    assert c.evidenceType=="IMAGE" and c.visualEvidence[0].page==1


def test_actual_responses_payload_has_page_labels_and_jpeg(fixture,monkeypatch):
    settings,req=fixture
    images=images_for_pdf(settings.upload_dir/"photo.pdf")
    def reply(payload,settings):
        if payload["text"]["format"]["name"] == "pdf_fact_links":
            return '{"links":[{"factIndex":0,"indicatorId":71}]}'
        content=payload["input"][0]["content"]
        assert any(c["type"]=="input_text" and "1" in c["text"] for c in content)
        encoded=next(c for c in content if c["type"]=="input_image")["image_url"]
        assert base64.b64decode(encoded.split(",",1)[1])==images[1]
        assert payload["model"]=="gpt-6-luna" and payload["store"] is False
        return json.dumps({"facts":[visual().model_dump(exclude={"indicatorId"})]})
    monkeypatch.setattr(engine,"response_json",reply)
    assert engine.responses_extract(req,[""],settings,images).candidates[0].evidenceType=="IMAGE"


@pytest.mark.parametrize("candidate,pages,rendered,code",[
    (visual(),[""],[],"UNGROUNDED_VISUAL"),
    (visual(visualEvidence=[dict(page=2,observation="other page",transcribedText=None)]),[""],[1],"UNGROUNDED_VISUAL"),
    (visual(measurements=[dict(sourceQuote="30 m3",metric="water",value="30",unit="m3",period=None,scope=None,kind="ACTUAL",aggregation=None)]),[""],[1],"VISUAL_MEASUREMENT_REQUIRES_REVIEW"),
    (visual(evidenceType="TEXT",quote="claim"),["claim"],[1],"UNGROUNDED_VISUAL"),
    (visual(evidenceType="MIXED",quote="invented literal"),["actual caption"],[1],"UNGROUNDED_CANDIDATE"),
])
def test_visual_cannot_become_literal_or_unsupported_measurement(fixture,candidate,pages,rendered,code):
    _,req=fixture
    with pytest.raises(engine.AnalysisError) as error:
        engine.validate_candidates([candidate],req,pages,rendered)
    assert error.value.code==code


@pytest.mark.parametrize("fail_last", [False, True])
def test_large_visual_pdf_batches_keep_original_pages(fixture, monkeypatch, fail_last):
    settings, req = fixture
    from pypdf import PdfReader, PdfWriter
    writer = PdfWriter()
    page = PdfReader(settings.upload_dir / "photo.pdf").pages[0]
    for _ in range(21):
        writer.add_page(page)
    with (settings.upload_dir / "many.pdf").open("wb") as target:
        writer.write(target)

    windows = []
    def model(payload, _settings):
        if payload["text"]["format"]["name"] == "pdf_fact_links":
            return '{"links":[{"factIndex":0,"indicatorId":71}]}'
        content = payload["input"][0]["content"]
        window = [p["page"] for p in json.loads(content[0]["text"])["pages"]]
        windows.append(window)
        assert sum(item["type"] == "input_image" for item in content) == len(window)
        if fail_last and window == [21]:
            raise engine.AnalysisError("ANALYSIS_TIMEOUT")
        item = visual()
        item.page = item.visualEvidence[0].page = window[-1]
        return json.dumps({"facts":[item.model_dump(exclude={"indicatorId"})]})
    monkeypatch.setattr(engine, "response_json", model)

    result = engine.screen_pdf(req.model_copy(update={"filePath": "many.pdf", "fileName": "many.pdf"}), settings)
    assert windows == [list(range(1, 11)), list(range(11, 21)), [21]]
    assert result.pageCount == 21
    if fail_last:
        assert result.errorCode == "ANALYSIS_TIMEOUT" and result.status == "PARTIAL"
        assert [item.visualEvidence[0].page for item in result.candidates] == [10, 20]
    else:
        assert result.status == "SUCCEEDED"
        assert [item.visualEvidence[0].page for item in result.candidates] == [10, 20, 21]


def test_page_preview_protocol_and_bounds(fixture,monkeypatch):
    settings,req=fixture
    monkeypatch.setattr("app.main.load_settings",lambda: settings)
    with TestClient(app) as client:
        body=dict(filePath=req.filePath,fileName=req.fileName,page=1)
        result=client.post("/screen/page",json=body)
        assert result.status_code==200 and result.headers["cache-control"]=="no-store"
        assert result.headers["content-type"]=="image/jpeg" and result.content.startswith(b"\xff\xd8")
        assert client.post("/screen/page",json={**body,"page":2}).status_code==404
        assert client.post("/screen/page",json={**body,"filePath":"../outside.pdf"}).status_code==404


def test_page_preview_renders_only_bytes_matching_saved_digest(fixture,monkeypatch):
    from hashlib import sha256
    settings,req=fixture
    monkeypatch.setattr("app.main.load_settings",lambda: settings)
    path=settings.upload_dir/req.filePath
    original=path.read_bytes()
    body=dict(filePath=req.filePath,fileName=req.fileName,page=1,expectedSha256=sha256(original).hexdigest())
    with TestClient(app) as client:
        first=client.post("/screen/page",json=body)
        assert first.status_code==200 and first.content.startswith(b"\xff\xd8")
        replacement=original+b"\n% synthetic file replacement\n"
        path.write_bytes(replacement)
        assert client.post("/screen/page",json=body).status_code==404
        assert client.post("/screen/page",json={**body,"expectedSha256":sha256(replacement).hexdigest()}).status_code==200
        path.write_bytes(original)
        assert client.post("/screen/page",json=body).content==first.content


def test_strict_schema_requires_new_fields_without_defaults():
    schema=engine.strict_schema(Extraction)
    c=schema["$defs"]["Candidate"]
    assert {"evidenceType","visualEvidence"}<=set(c["required"])
    assert "default" not in c["properties"]["evidenceType"]


def annotated_pdf(path, photo, subtype="/Stamp", flags=0):
    from pypdf import PdfReader, PdfWriter
    from pypdf.generic import ArrayObject, DecodedStreamObject, DictionaryObject, NameObject, NumberObject
    name = NameObject
    writer = PdfWriter()
    page = writer.add_blank_page(400, 300)
    if subtype == "/Redact":
        font = DictionaryObject({name("/Type"): name("/Font"), name("/Subtype"): name("/Type1"),
                                 name("/BaseFont"): name("/Helvetica")})
        page[name("/Resources")] = DictionaryObject({name("/Font"): DictionaryObject({name("/F1"): font})})
        text = DecodedStreamObject()
        text.set_data(b"BT /F1 12 Tf 40 100 Td (SYNTHETIC REDACTION TEST) Tj ET")
        page[name("/Contents")] = writer._add_object(text)
    images = PdfReader(photo).pages[0]["/Resources"]["/XObject"]
    image = next(iter(images.values())).clone(writer)
    appearance = DecodedStreamObject()
    appearance.update({name("/Type"): name("/XObject"), name("/Subtype"): name("/Form"),
                       name("/BBox"): ArrayObject([NumberObject(n) for n in (0, 0, 300, 200)]),
                       name("/Resources"): DictionaryObject({name("/XObject"): DictionaryObject({name("/Photo"): image})})})
    appearance.set_data(b"q 300 0 0 200 0 0 cm /Photo Do Q")
    writer.add_annotation(0, DictionaryObject({
        name("/Type"): name("/Annot"), name("/Subtype"): name(subtype), name("/F"): NumberObject(flags),
        name("/Rect"): ArrayObject([NumberObject(n) for n in (30, 30, 330, 230)]),
        name("/AP"): DictionaryObject({name("/N"): writer._add_object(appearance)}),
    }))
    writer.write(path)


def test_photo_in_stamp_appears_in_the_model_input(fixture, monkeypatch):
    settings, req = fixture
    path = settings.upload_dir / "stamp.pdf"
    annotated_pdf(path, settings.upload_dir / "photo.pdf")
    req = req.model_copy(update={"filePath": path.name, "fileName": path.name})
    def extract(req, pages, settings, images, **kwargs):
        assert not any(pages) and list(images) == [1]
        with Image.open(io.BytesIO(images[1])) as jpeg:
            assert jpeg.convert("RGB").getextrema() != ((255, 255),) * 3
        return Extraction(candidates=[visual(period="2026", scope="unverified")])
    monkeypatch.setattr(engine, "responses_extract", extract)
    result = engine.screen_pdf(req, settings)
    assert result.status == "SUCCEEDED"
    assert result.candidates[0].period is None and result.candidates[0].scope is None


def test_hidden_stamp_is_not_an_image_source(fixture, monkeypatch):
    from pypdfium2 import raw
    settings, req = fixture
    path = settings.upload_dir / "hidden.pdf"
    annotated_pdf(path, settings.upload_dir / "photo.pdf", flags=raw.FPDF_ANNOT_FLAG_HIDDEN)
    req = req.model_copy(update={"filePath": path.name, "fileName": path.name})
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: pytest.fail("숨긴 주석을 전송"))
    assert engine.screen_pdf(req, settings).status == "NO_TEXT"


def test_textless_vector_page_is_distinct_from_empty_page(fixture, monkeypatch):
    from pypdf import PdfWriter
    from pypdf.generic import DecodedStreamObject, NameObject
    settings, req = fixture
    path = settings.upload_dir / "vector.pdf"
    writer = PdfWriter()
    writer.add_blank_page(100, 100)
    vector = writer.add_blank_page(100, 100)
    stream = DecodedStreamObject()
    stream.set_data(b"0 0.6 0 rg 10 10 70 70 re f")
    vector[NameObject("/Contents")] = writer._add_object(stream)
    writer.write(path)
    req = req.model_copy(update={"filePath": path.name, "fileName": path.name})
    def extract(req, pages, settings, images, **kwargs):
        assert list(images) == [2]
        return Extraction(candidates=[visual(page=2, visualEvidence=[dict(page=2, observation="Green area", transcribedText=None)])])
    monkeypatch.setattr(engine, "responses_extract", extract)
    assert engine.screen_pdf(req, settings).candidates[0].page == 2


def test_unapplied_redaction_is_blocked_before_model_or_preview(fixture, monkeypatch):
    settings, req = fixture
    path = settings.upload_dir / "redact.pdf"
    annotated_pdf(path, settings.upload_dir / "photo.pdf", subtype="/Redact")
    req = req.model_copy(update={"filePath": path.name, "fileName": path.name})
    assert "SYNTHETIC REDACTION TEST" in engine.read_pages(req, settings.upload_dir)[0]
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: pytest.fail("미적용 가림 문서를 전송"))
    result = engine.screen_pdf(req, settings)
    assert result.errorCode == "UNAPPLIED_REDACTION" and result.candidates == []
    with pytest.raises(engine.AnalysisError, match="UNAPPLIED_REDACTION"):
        images_for_pdf(path, 1)


def test_mixed_page_keeps_literal_caption_separate_from_image_reading(fixture, monkeypatch):
    from pypdf import PdfReader, PdfWriter
    from pypdf.generic import DecodedStreamObject, DictionaryObject, NameObject
    settings, req = fixture
    path = settings.upload_dir / "mixed.pdf"
    writer = PdfWriter()
    page = writer.add_page(PdfReader(settings.upload_dir / "photo.pdf").pages[0])
    name = NameObject
    page["/Resources"][name("/Font")] = DictionaryObject({name("/F1"): DictionaryObject({
        name("/Type"): name("/Font"), name("/Subtype"): name("/Type1"), name("/BaseFont"): name("/Helvetica")
    })})
    contents = DecodedStreamObject()
    contents.set_data(page.get_contents().get_data() + b"\nBT /F1 12 Tf 25 30 Td (Pilot design under review.) Tj ET")
    page[name("/Contents")] = writer._add_object(contents)
    writer.write(path)
    req = req.model_copy(update={"filePath": path.name, "fileName": path.name})
    def extract(req, pages, settings, images, **kwargs):
        assert "Pilot design under review." in pages[0] and list(images) == [1]
        return Extraction(candidates=[visual(evidenceType="MIXED", quote="Pilot design under review.",
            visualEvidence=[dict(page=1, observation="Diagram shows a tank and treatment bed.", transcribedText="proposal")])])
    monkeypatch.setattr(engine, "responses_extract", extract)
    result = engine.screen_pdf(req, settings)
    assert result.status == "SUCCEEDED"
    candidate = result.candidates[0]
    assert candidate.quote == candidate.valueText == "Pilot design under review."
    assert candidate.visualEvidence[0].transcribedText == "proposal" and candidate.measurements == []
