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
def fixture(tmp_path):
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
    monkeypatch.setattr(engine,"responses_extract",lambda req,pages,settings,images: Extraction(candidates=[visual()]))
    result=engine.screen_pdf(req,settings)
    assert result.status=="SUCCEEDED"
    c=result.candidates[0]
    assert c.quote=="" and c.statementKind=="UNCLEAR" and c.measurements==[]
    assert c.evidenceType=="IMAGE" and c.visualEvidence[0].page==1


def test_actual_responses_payload_has_page_labels_and_jpeg(fixture,monkeypatch):
    settings,req=fixture
    images=images_for_pdf(settings.upload_dir/"photo.pdf")
    def reply(payload,settings):
        content=payload["input"][0]["content"]
        assert any(c["type"]=="input_text" and "1" in c["text"] for c in content)
        encoded=next(c for c in content if c["type"]=="input_image")["image_url"]
        assert base64.b64decode(encoded.split(",",1)[1])==images[1]
        assert payload["model"]=="gpt-6-luna" and payload["store"] is False
        return Extraction(candidates=[visual()]).model_dump_json()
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


def test_visual_limit_fails_explicitly_without_silent_subset(fixture,monkeypatch):
    settings,req=fixture
    from pypdf import PdfReader,PdfWriter
    writer=PdfWriter()
    page=PdfReader(settings.upload_dir/"photo.pdf").pages[0]
    for _ in range(21): writer.add_page(page)
    with (settings.upload_dir/"many.pdf").open("wb") as target: writer.write(target)
    result=engine.screen_pdf(req.model_copy(update={"filePath":"many.pdf","fileName":"many.pdf"}),settings)
    assert result.errorCode=="VISUAL_DOCUMENT_LIMIT" and result.candidates==[]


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


def test_strict_schema_requires_new_fields_without_defaults():
    schema=engine.strict_schema(Extraction)
    c=schema["$defs"]["Candidate"]
    assert {"evidenceType","visualEvidence"}<=set(c["required"])
    assert "default" not in c["properties"]["evidenceType"]
