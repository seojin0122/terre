"""PNG/JPG evidence requests use real file checks + OCR text, never fabricated vision facts."""
from hashlib import sha256
import json

from fastapi.testclient import TestClient
from PIL import Image
import pytest

from app.main import app
from app.renewal_docai import analyze


QUOTE = "The board supervises biodiversity policy and approves the annual action plan."
INDICATOR = {"id": 1, "framework": "TNFD", "code": "Governance A", "name": "Board oversight",
             "requirements": "Describe board oversight of biodiversity policy", "inputType": "text", "siteScoped": False}


def fixture(tmp_path, monkeypatch, mime="image/png"):
    monkeypatch.setenv("UPLOAD_DIR", str(tmp_path))
    monkeypatch.setenv("DOC_ANALYSIS_ENABLED", "true")
    path = tmp_path / "opaque-original"
    with Image.new("RGB", (120, 80), "white") as image:
        image.save(path, "PNG" if mime == "image/png" else "JPEG")
    digest = sha256(path.read_bytes()).hexdigest()
    return {"filePath": path.name, "expectedSha256": digest, "mime": mime,
            "framework": "TNFD", "documentKind": "DOCUMENT", "pages": [{"page": 1}],
            "indicators": [INDICATOR], "ocrBlocks": [{"text": QUOTE, "region": [0.1, 0.2, 0.9, 0.3], "confidence": .98}]}


def model(monkeypatch, pointer=None, expected_blocks=None):
    calls = []
    def call(instructions, content, name, schema, max_tokens, usage):
        calls.append(content)
        if name == "image_source_pointers":
            assert all(c["type"] == "input_text" for c in content)
            assert json.loads(content[0]["text"])["pages"] == [{"page": 1, "source": "OCR", "blocks": expected_blocks or [{"id": 1, "text": QUOTE}]}]
            definition = schema["$defs"]["ImageSourcePointer"]["properties"]
            assert definition["page"]["enum"] == [1]
            assert "quote" not in definition and "valueText" not in definition
            return {"facts": [{"page": 1, "startBlock": 1, "endBlock": 1, "statementKind": "DOCUMENTED",
                              "period": None, "scope": None, "measurements": [], **(pointer or {})}]}
        return {"links": [{"factIndex": 0, "indicatorId": 1, "reason": "Board supervision is stated.", "reviewNotes": []}]}
    monkeypatch.setattr(analyze, "call_gms", call)
    return calls


@pytest.mark.parametrize("mime", ["image/png", "image/jpeg"])
def test_image_inspection_and_actual_ocr_facts_feed_same_candidate_pipeline(monkeypatch, tmp_path, mime):
    req = fixture(tmp_path, monkeypatch, mime)
    original = (tmp_path / req["filePath"]).read_bytes()
    calls = model(monkeypatch)
    with TestClient(app) as client:
        inspected = client.post("/renewal-doc/inspect", json={k: req[k] for k in ["filePath", "expectedSha256", "mime"]})
        assert inspected.status_code == 200, inspected.text
        assert inspected.json()["pageCount"] == 1
        assert inspected.json()["pages"][0]["kind"] == "SCAN"
        result = client.post("/renewal-doc/unit", json=req)
        assert result.status_code == 200, result.text
        body = result.json()
        assert body["status"] == "DONE", body
        candidate, = body["candidates"]
        assert candidate["quote"] == QUOTE
        assert candidate["indicatorId"] == 1
        assert candidate["source"] == "IMAGE" and candidate["checkState"] == "IMAGE_ONLY"
        assert candidate["regions"] == []  # independent OCR check must still confirm and locate the quote
        assert len(calls) == 2
    assert (tmp_path / req["filePath"]).read_bytes() == original


@pytest.mark.parametrize("extra", [{"quote": "The company protects every species."}, {"valueText": "invented 12345 ha"}, {"blockIds": [1, 3]}])
def test_image_invented_words_or_free_block_stitching_are_not_model_output_fields(monkeypatch, tmp_path, extra):
    req = fixture(tmp_path, monkeypatch)
    model(monkeypatch, extra)
    with TestClient(app) as client:
        result = client.post("/renewal-doc/unit", json=req)
    assert result.status_code != 200
    assert result.json()["code"] == "INVALID_ANALYZER_OUTPUT"


@pytest.mark.parametrize("pointer", [{"page": 11}, {"startBlock": 0}, {"startBlock": -1}, {"endBlock": 2}, {"startBlock": 2, "endBlock": 1}])
def test_image_physical_page_and_actual_contiguous_block_bounds_are_checked(monkeypatch, tmp_path, pointer):
    req = fixture(tmp_path, monkeypatch)
    model(monkeypatch, pointer)
    with TestClient(app) as client:
        result = client.post("/renewal-doc/unit", json=req)
    assert result.status_code != 200
    assert result.json()["code"] == "INVALID_ANALYZER_OUTPUT"


def test_image_contiguous_range_cannot_exceed_the_existing_quote_limit(monkeypatch, tmp_path):
    req = fixture(tmp_path, monkeypatch)
    req['ocrBlocks'][0]['text'] = 'x' * 1801
    model(monkeypatch, expected_blocks=[{'id':1,'text':'x'*1801}])
    with TestClient(app) as client:
        result = client.post('/renewal-doc/unit',json=req)
    assert result.status_code != 200
    assert result.json()['code'] == 'INVALID_ANALYZER_OUTPUT'


def test_image_metadata_and_measurement_guesses_cannot_add_values_to_original(monkeypatch, tmp_path):
    req = fixture(tmp_path, monkeypatch)
    model(monkeypatch, {'period':'2025','scope':'invented facility','measurements':[
        {'sourceQuote':QUOTE,'metric':'Restoration area','value':'12345','unit':'ha','period':None,'scope':None,'kind':'ACTUAL','aggregation':None}]})
    with TestClient(app) as client:
        result = client.post('/renewal-doc/unit',json=req)
    assert result.status_code == 200, result.text
    candidate, = result.json()['candidates']
    assert candidate['quote'] == QUOTE and '12345' not in candidate['quote']
    assert candidate['measurements'] == [] and candidate['scope'] is None and candidate['period'] is None


def test_multicolumn_ocr_uses_same_reading_order_for_pointers_and_independent_check(monkeypatch, tmp_path):
    req = fixture(tmp_path, monkeypatch)
    left1 = 'The board supervises biodiversity policy.'
    left2 = 'The board approves the annual biodiversity action plan.'
    right1, right2 = 'Other chart share 50%.', 'Other chart share 25%.'
    # Deliberately unordered engine output: coordinates, rather than model ordering, determine IDs.
    req['ocrBlocks'] = [
        {'text':left2,'region':[.1,.4,.4,.5],'confidence':.98},
        {'text':right1,'region':[.6,.2,.9,.3],'confidence':.98},
        {'text':right2,'region':[.6,.4,.9,.5],'confidence':.98},
        {'text':left1,'region':[.1,.2,.4,.3],'confidence':.98},
    ]
    model(monkeypatch, {'startBlock':3,'endBlock':3}, expected_blocks=[
        {'id':1,'text':left1},{'id':2,'text':right1},{'id':3,'text':left2},{'id':4,'text':right2}])
    with TestClient(app) as client:
        result = client.post('/renewal-doc/unit',json=req)
        assert result.status_code == 200, result.text
        body = result.json()
        candidate, = body['candidates']
        assert candidate['quote'] == left2
        assert right1 not in candidate['quote'] and right2 not in candidate['quote']
        assert body['facts']['facts'][0]['sourceBlocks'] == [3,3]
        checked = client.post('/renewal-doc/ocr-check',json={
            'page':1,'framework':'TNFD','blocks':req['ocrBlocks'],'indicators':[INDICATOR],
            'candidates':[{**candidate,'ordinal':0}]})
        assert checked.status_code == 200, checked.text
        verified, = checked.json()['results']
        assert verified['checkState'] == 'OCR_MATCHED'
        assert verified['regions'] and all(region[2] <= .4 for region in verified['regions'])


def test_empty_ocr_is_no_evidence_without_model_and_absent_ocr_is_failure(monkeypatch, tmp_path):
    req = fixture(tmp_path, monkeypatch)
    monkeypatch.setattr(analyze, "call_gms", lambda *args: pytest.fail("No OCR text must never call GMS"))
    with TestClient(app) as client:
        empty = client.post("/renewal-doc/unit", json={**req, "ocrBlocks": []})
        assert empty.status_code == 200 and empty.json()["status"] == "NO_EVIDENCE"
        missing = client.post("/renewal-doc/unit", json={**req, "ocrBlocks": None})
        assert missing.status_code != 200 and missing.json()["code"] == "OCR_UNAVAILABLE"


def test_image_hash_mime_page_and_paid_material_guards_precede_model(monkeypatch, tmp_path):
    req = fixture(tmp_path, monkeypatch)
    monkeypatch.setattr(analyze, "call_gms", lambda *args: pytest.fail("Invalid or restricted source must not call GMS"))
    with TestClient(app) as client:
        for changes, code in [({"expectedSha256": "0" * 64}, "SOURCE_CHANGED"),
                              ({"mime": "image/jpeg"}, "INVALID_IMAGE"),
                              ({"pages": [{"page": 2}]}, "PAGE_NOT_FOUND"),
                              ({"documentKind": "IBAT"}, "MATERIAL_ANALYSIS_NOT_ALLOWED"),
                              ({"documentKind": "WWF_BRF"}, "MATERIAL_ANALYSIS_NOT_ALLOWED")]:
            reply = client.post("/renewal-doc/unit", json={**req, **changes})
            assert reply.status_code != 200, reply.text
            assert reply.json()["code"] == code, reply.text
