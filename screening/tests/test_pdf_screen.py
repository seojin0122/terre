import json
from dataclasses import replace
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from pypdf import PdfWriter

from app.config import Settings
from app.main import app
from app.pdf_models import Candidate, Extraction, ScreenRequest, Measurement
from app import pdf_screen as engine

FIXTURES = Path(__file__).parent / "fixtures" / "disclosure"


@pytest.fixture
def settings(tmp_path):
    return Settings("api", tmp_path, "https://gms.ssafy.io/gmsapi/api.openai.com/v1", "fixture-key", "gpt-6-luna")


@pytest.fixture
def screen_request(settings):
    (settings.upload_dir / "report.pdf").write_bytes((FIXTURES / "synthetic-report.pdf").read_bytes())
    indicators = json.loads((FIXTURES / "indicators.json").read_text(encoding="utf-8"))
    return ScreenRequest(filePath="report.pdf", fileName="arbitrary-report.pdf", indicators=indicators)


def candidate(quote="The board reviews nature risks.", **kwargs):
    return Candidate(indicatorId=1000, page=1, quote=quote, valueText=quote,
                     statementKind="DOCUMENTED", period=None, scope=None, measurements=[], **kwargs)


def measurement(quote="Water 82,000 m³", value="82000", unit="m³", kind="ACTUAL"):
    from app.pdf_semantics import metric_key
    return dict(sourceQuote=quote, metric=metric_key(quote) or "water", value=value, unit=unit,
                period=None, scope=None, kind=kind, aggregation="sum")


def test_real_pdf_pages_and_nonportable_ids(screen_request, settings):
    pages = engine.read_pages(screen_request, settings.upload_dir)
    assert len(pages) == 3
    assert "이사회" in pages[0] and "COD" in pages[2]
    assert all(i.id >= 1000 for i in screen_request.indicators)


@pytest.mark.parametrize("name,data,code,status", [
    ("report.csv", b"a,b", "UNSUPPORTED_FILE", "UNSUPPORTED"),
    ("report.pdf", b"", "EMPTY_FILE", "INVALID_FILE"),
    ("report.pdf", b"not pdf", "INVALID_PDF", "INVALID_FILE"),
    ("report.pdf", b"%PDF-1.7 broken", None, "INVALID_FILE"),
])
def test_invalid_documents_are_not_no_evidence(settings, screen_request, name, data, code, status):
    (settings.upload_dir / name).write_bytes(data)
    req = screen_request.model_copy(update={"filePath": name, "fileName": name})
    res = engine.screen_pdf(req, settings)
    assert res.status == status and res.candidates == []
    if code:
        assert res.errorCode == code


@pytest.mark.parametrize("path", ["../outside.pdf", "//server/private.pdf", "\\\\server\\private.pdf", "missing.pdf", "bad\x00.pdf"])
def test_path_rejection(settings, screen_request, path):
    result = engine.screen_pdf(screen_request.model_copy(update={"filePath": path}), settings)
    assert result.status == "INVALID_FILE"
    assert result.errorCode == "FILE_UNAVAILABLE"


def test_symlink_outside_upload_root_is_rejected(settings, screen_request, tmp_path):
    outside = tmp_path.parent / (tmp_path.name + "-outside.pdf")
    outside.write_bytes(b"%PDF-1.7")
    link = tmp_path / "link.pdf"
    try:
        link.symlink_to(outside)
    except OSError:
        pytest.skip("이 Windows 계정에 심볼릭 링크 권한이 없음")
    result = engine.screen_pdf(screen_request.model_copy(update={"filePath": "link.pdf"}), settings)
    assert result.errorCode == "FILE_UNAVAILABLE"


def test_no_text_does_not_call_model(settings, screen_request, monkeypatch):
    writer = PdfWriter()
    for _ in range(2):
        writer.add_blank_page(100, 100)
    writer.write(settings.upload_dir / "report.pdf")
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: pytest.fail("본문이 없는데 호출"))
    result = engine.screen_pdf(screen_request, settings)
    assert result.status == "NO_TEXT" and result.pageCount == 2


def test_no_evidence_is_successful_extraction_without_candidates(settings, screen_request, monkeypatch):
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: Extraction(candidates=[]))
    result = engine.screen_pdf(screen_request, settings)
    assert result.status == "NO_EVIDENCE" and result.errorCode is None


def test_processing_failure_is_not_success(settings, screen_request, monkeypatch):
    def fail(*args, **kwargs):
        raise RuntimeError("private document content")
    monkeypatch.setattr(engine, "responses_extract", fail)
    result = engine.screen_pdf(screen_request, settings)
    assert result.status == "FAILED" and result.errorCode == "PROCESSING_FAILED"
    assert "private" not in result.model_dump_json()


@pytest.mark.parametrize("error", ["ANALYSIS_TIMEOUT", "UPSTREAM_REJECTED", "INVALID_ANALYZER_OUTPUT", "ANALYSIS_REFUSED"])
def test_upstream_failure_preserved(settings, screen_request, monkeypatch, error):
    def fail(*args, **kwargs):
        raise engine.AnalysisError(error)
    monkeypatch.setattr(engine, "responses_extract", fail)
    result = engine.screen_pdf(screen_request, settings)
    assert result.status == "FAILED" and result.errorCode == error


@pytest.mark.parametrize("field,value", [("indicatorId", 777), ("page", 4), ("quote", "fabricated quote")])
def test_ungrounded_candidates_fail(settings, screen_request, field, value):
    c = candidate().model_copy(update={field: value})
    with pytest.raises(engine.AnalysisError, match="UNGROUNDED_CANDIDATE"):
        engine.validate_candidates([c], screen_request, ["The board reviews nature risks."])


@pytest.mark.parametrize("quote,kind", [
    ("지역주민 간담회 실적은 없으며 정책은 제정하지 않았다.", "NEGATIVE"),
    ("전사 관리대장에 편입하지 않았다.", "NEGATIVE"),
    ("전환계획은 승인되지 않았다.", "NEGATIVE"),
    ("외부 도구의 결과를 포함하지 않았다.", "NEGATIVE"),
    ("2027년 녹지 조성안을 검토하고 있다.", "PLANNED"),
    ("토양 배출은 측정하지 않았다.", "NOT_MEASURED"),
])
def test_negative_and_future_statements_are_not_positive(settings, screen_request, quote, kind):
    c = candidate(quote)
    result = engine.validate_candidates([c], screen_request, [quote])
    assert result[0].statementKind == kind


def test_scope_caveat_does_not_discard_valid_measurements(screen_request):
    quote = "용수 사용량은 82,000 m³다. 전사 합산값으로 해석하지 않는다."
    c = candidate(quote)
    c.measurements = [__import__("app.pdf_models", fromlist=["Measurement"]).Measurement(
        **measurement("용수 사용량은 82,000 m³다."))]
    result = engine.validate_candidates([c], screen_request, [quote])
    assert result[0].measurements[0].value == "82000"
    assert result[0].measurements[0].kind == "ACTUAL"


@pytest.mark.parametrize("m", [
    measurement("Water 82,000 m³", value="83000"),
    measurement("Water 82,000 m³", unit="mg/L"),
    measurement("Water 82,000 m³", value="NaN"),
    measurement("Not in document", value="82000"),
    measurement("3월 board 회", value="3", unit="회"),
    measurement("미측정 0 m³", value="0"),
])
def test_fabricated_or_unpaired_measurements_rejected(screen_request, m):
    from app.pdf_models import Measurement
    quote = "Water 82,000 m³. 3월 board 회. 미측정 0 m³."
    c = candidate(quote)
    c.measurements = [Measurement(**m)]
    with pytest.raises(engine.AnalysisError):
        engine.validate_candidates([c], screen_request, [quote])


def test_mixed_units_and_multiple_target_items_preserved(screen_request):
    from app.pdf_models import Measurement
    quote = "Water 65,600 m³\nCOD 18.0 mg/L\nTemperature 23.0 °C"
    c = candidate(quote)
    c.measurements = [Measurement(**measurement(q, v, u)) for q,v,u in [
        ("Water 65,600 m³","65600","m³"),("COD 18.0 mg/L","18","mg/L"),("Temperature 23.0 °C","23","°C")]]
    other = c.model_copy(update={"indicatorId":1001}, deep=True)
    result = engine.validate_candidates([c, c.model_copy(deep=True), other], screen_request, [quote])
    assert len(result) == 2
    assert [m.unit for m in result[0].measurements] == ["m³", "mg/L", "°C"]


def test_same_quote_different_measurements_are_not_lost(screen_request):
    from app.pdf_models import Measurement
    quote = "Water 65,600 m³ / COD 18.0 mg/L / Temperature 23.0 °C"
    first = candidate(quote)
    first.measurements = [Measurement(**measurement("Water 65,600 m³", "65600", "m³"))]
    second = first.model_copy(deep=True)
    second.measurements = [Measurement(**measurement("COD 18.0 mg/L", "18.0", "mg/L")),
                           Measurement(**measurement("Temperature 23.0 °C", "23.0", "°C"))]
    result = engine.validate_candidates([first, second], screen_request, [quote])
    assert len(result) == 2
    assert {m.unit for c in result for m in c.measurements} == {"m³", "mg/L", "°C"}


def test_duplicate_indicator_ids_rejected(settings, screen_request):
    screen_request.indicators.append(screen_request.indicators[0])
    assert engine.screen_pdf(screen_request, settings).errorCode == "INVALID_INDICATORS"


class FakeResponse:
    status_code = 200
    def __init__(self, envelope):
        self.envelope = envelope
    async def __aenter__(self): return self
    async def __aexit__(self, *args): pass
    async def aiter_bytes(self): yield json.dumps(self.envelope).encode()


def fake_client(monkeypatch, response, capture):
    class Client:
        def __init__(self, **kwargs): capture["options"] = kwargs
        async def __aenter__(self): return self
        async def __aexit__(self, *args): pass
        def stream(self, method, url, **kwargs):
            capture.update(method=method, url=url, **kwargs)
            if isinstance(response, list):
                capture.setdefault("requests", []).append(kwargs["json"])
                return response.pop(0)
            return response
    monkeypatch.setattr(engine.httpx2, "AsyncClient", Client)


def envelope(text='{"candidates":[]}'):
    return {"status":"completed", "output":[{"type":"reasoning"}, {"type":"message",
            "content":[{"type":"output_text","text":text}]}]}


def test_responses_protocol_and_dynamic_definitions(settings, screen_request, monkeypatch):
    seen = {}
    fact = candidate("arbitrary PDF").model_dump(exclude={"indicatorId"})
    fake_client(monkeypatch, [
        FakeResponse(envelope(json.dumps({"facts": [fact]}))),
        FakeResponse(envelope('{"links":[{"factIndex":0,"indicatorId":1000}]}')),
    ], seen)
    result = engine.responses_extract(screen_request, ["arbitrary PDF"], settings)
    assert result.candidates[0].indicatorId == 1000
    assert result.candidates[0].quote == "arbitrary PDF"
    assert seen["url"] == settings.llm_api_base + "/responses"
    assert seen["json"]["model"] == "gpt-6-luna"
    assert seen["json"]["store"] is False
    assert seen["json"]["text"]["format"]["type"] == "json_schema"
    assert seen["options"]["follow_redirects"] is False
    assert len(seen["requests"]) == 2
    original = json.loads(seen["requests"][0]["input"][0]["content"][0]["text"])
    assert original["pages"] == [{"page": 1, "text": "arbitrary PDF", "source": "PDF_TEXT"}]
    mapping = json.loads(seen["requests"][1]["input"])
    assert mapping["indicators"][0]["id"] == 1000
    assert mapping["facts"][0]["quote"] == "arbitrary PDF"
    assert set(seen["json"]["text"]["format"]["schema"]["$defs"]["FactLink"]["properties"]) == {"factIndex", "indicatorId"}


@pytest.mark.parametrize("data,code", [
    ({"status":"incomplete","output":[]}, "INCOMPLETE_ANALYSIS"),
    ({"status":"completed","output":[{"type":"message","content":[{"type":"refusal"}]}]}, "ANALYSIS_REFUSED"),
    (envelope("not json"), "INVALID_ANALYZER_OUTPUT"),
    (envelope('{"candidates":[],"unknown":1}'), "INVALID_ANALYZER_OUTPUT"),
])
def test_bad_responses_envelopes_fail(settings, screen_request, monkeypatch, data, code):
    fake_client(monkeypatch, FakeResponse(data), {})
    with pytest.raises(engine.AnalysisError, match=code):
        engine.responses_extract(screen_request, ["PDF"], settings)


def test_rules_mode_does_not_masquerade_as_api_success(settings, screen_request):
    with pytest.raises(engine.AnalysisError, match="ANALYZER_NOT_CONFIGURED"):
        engine.responses_extract(screen_request, ["PDF"], replace(settings, llm_provider="rules"))

def test_unique_source_anchors_restore_original_instead_of_model_paraphrase():
    opening = "The original opening is unique and includes context. "
    ending = " This original ending uniquely identifies this passage."
    original = opening + "원문에 있는 중간 설명을 그대로 보존한다." + ending
    shortened = opening + "모델이 바꾼 중간 설명." + ending
    assert engine.source_span(shortened, original) == original
    with pytest.raises(engine.AnalysisError):
        engine.source_span("a" * 45 + " fabricated " + "y" * 45, original)


def test_accepted_source_text_replaces_unchecked_summary(screen_request):
    c = candidate()
    c.valueText = "The full disclosure is fulfilled and verified."
    result = engine.validate_candidates([c], screen_request, [c.quote])
    assert result[0].valueText == c.quote


def test_upper_bound_qualifier_is_not_part_of_unit(screen_request):
    from app.pdf_models import Measurement
    quote = "용수 사용량 목표는 111,600 m³ 이하로 줄이는 것이다."
    c = candidate(quote)
    c.measurements = [Measurement(**measurement(quote, "111600", "m³ 이하", "TARGET"))]
    actual = engine.validate_candidates([c], screen_request, [quote])[0].measurements[0]
    assert actual.unit == "m³" and "이하" in actual.aggregation


def test_fixture_positive_items_pages_scope_and_composite_values(screen_request, settings):
    # 기록된 외부 응답은 테스트에서만 읽는다. 실제 분석 입력은 PDF와 활성 항목 정의뿐이다.
    recorded = Extraction.model_validate_json((FIXTURES / "synthetic-responses-output.json").read_text(encoding="utf-8"))
    pages = engine.read_pages(screen_request, settings.upload_dir)
    result = engine.validate_candidates(recorded.candidates, screen_request, pages)
    by_id = {}
    for c in result: by_id.setdefault(c.indicatorId, []).append(c)
    expected = json.loads((FIXTURES / "expected.json").read_text(encoding="utf-8"))
    for entry in expected["expectedPositiveCandidates"]:
        item_id = next(i.id for i in screen_request.indicators if i.code == entry["code"])
        assert any(c.page == entry["sourcePage"] for c in by_id[item_id])
        assert any(c.statementKind == "DOCUMENTED" for c in by_id[item_id])
        assert all(engine.compact(c.quote) in engine.compact(pages[c.page - 1]) for c in by_id[item_id])
    c2 = by_id[1005][0]
    assert {(m.value, m.unit) for m in c2.measurements} >= {("65600", "m³"), ("18.0", "mg/L"), ("23.0", "°C")}
    assert "청명" in c2.scope and "1~9월" in c2.period
    target = by_id[1003][0]
    assert any(m.kind == "BASELINE" and m.value == "120000" and "2025" in m.period for m in target.measurements)
    assert any(m.kind == "TARGET" and m.value == "111600" and "2026" in m.period for m in target.measurements)
    for item_id in range(1006, 1012):
        assert all(c.statementKind != "DOCUMENTED" for c in by_id[item_id])
    assert all(m.value is None for c in by_id[1011] for m in c.measurements)
    assert not any("큰고니" in c.valueText for c in result)


def test_internal_api_contract_no_arbitrary_extra_fields(settings, screen_request, monkeypatch):
    monkeypatch.setenv("LLM_PROVIDER","api")
    monkeypatch.setenv("UPLOAD_DIR",str(settings.upload_dir))
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: Extraction(candidates=[]))
    with TestClient(app) as client:
        assert client.post("/screen",json={**screen_request.model_dump(), "unknown":"value"}).status_code == 422
        response = client.post("/screen",json=screen_request.model_dump())
        assert response.status_code == 200 and response.json()["status"] == "NO_EVIDENCE"

@pytest.mark.parametrize("limit", ["MAX_BYTES", "MAX_PAGES", "MAX_CHARS"])
def test_document_limits_do_not_silently_truncate(screen_request, settings, monkeypatch, limit):
    monkeypatch.setattr(engine, limit, 1)
    result = engine.screen_pdf(screen_request, settings)
    assert result.status == "INVALID_FILE" and result.errorCode == "DOCUMENT_LIMIT"


def test_encrypted_pdf_requires_an_unlocked_file(screen_request, settings):
    writer = PdfWriter()
    writer.add_blank_page(width=100, height=100)
    writer.encrypt("fixture-password")
    writer.write(settings.upload_dir / "report.pdf")
    result = engine.screen_pdf(screen_request, settings)
    assert result.status == "INVALID_FILE" and result.errorCode == "ENCRYPTED_PDF"


def test_ambiguous_source_anchor_is_rejected():
    quote = "a" * 45 + "changed content" + "z" * 45
    original = "a" * 45 + "original content" + "z" * 45
    with pytest.raises(engine.AnalysisError):
        engine.source_span(quote, original)


@pytest.mark.parametrize("quote,page",[(" \t\n","A real page"),("text"," \t\r\n"),("","")])
def test_empty_normalized_source_span_is_rejected(quote,page):
    with pytest.raises(engine.AnalysisError,match="UNGROUNDED_CANDIDATE"):
        engine.source_span(quote,page)


@pytest.mark.parametrize("quote",[" ","\t\r\n","\u00a0\u2003"])
def test_whitespace_candidate_cannot_become_whole_page(screen_request,settings,monkeypatch,quote):
    # 실제 PDF 읽기부터 원문 검증까지 제품 경로로 확인한다.
    monkeypatch.setattr(engine,"responses_extract",lambda *args, **kwargs: Extraction(candidates=[candidate(quote=quote)]))
    result=engine.screen_pdf(screen_request,settings)
    assert result.status=="FAILED" and result.candidates==[] and result.errorCode=="UNGROUNDED_CANDIDATE"


@pytest.mark.parametrize("quote",[" ","\t\r\n"])
def test_whitespace_measurement_quote_with_null_value_is_rejected(screen_request,settings,monkeypatch,quote):
    page=engine.read_pages(screen_request,settings.upload_dir)[0]
    c=candidate(quote=page)
    c.measurements=[Measurement(**measurement(quote=quote,value=None,unit=None,kind="UNKNOWN"))]
    monkeypatch.setattr(engine,"responses_extract",lambda *args, **kwargs: Extraction(candidates=[c]))
    result=engine.screen_pdf(screen_request,settings)
    assert result.status == "PARTIAL" and result.errorCode == "UNGROUNDED_MEASUREMENT"
    assert result.candidates and all(c.measurements == [] for c in result.candidates)
    assert result.candidates[0].quote == page.strip()


@pytest.mark.parametrize("source,value,unit",[
    ("COD 18 mg/L","18","mg"),("Water 82,000 m³","82000","m"),
    ("Area 8 m²","8","m"),("Rate 1.5 m³/s","1.5","m³"),
    ("COD 18 mg / L","18","mg"),("Rate 10 mg/L/day","10","mg/L"),
])
def test_unit_prefix_is_not_the_source_unit(screen_request,source,value,unit):
    c=candidate(quote=source);c.measurements=[Measurement(**measurement(quote=source,value=value,unit=unit))]
    with pytest.raises(engine.AnalysisError,match="UNGROUNDED_MEASUREMENT"):
        engine.validate_candidates([c],screen_request,[source])


@pytest.mark.parametrize("source,value,unit",[
    ("Water 82,000.5 m³","82000.5","m³"),("COD 18.0 mg/L","18","mg/L"),
    ("Temperature -2.5 °C","-2.5","°C"),("Area 8 m²","8","m²"),
    ("Rate 1.5 m³/s","1.5","m³/s"),("COD 18\n mg /\n L","18","mg/L"),
    ("방류량 5\n m³로 측정했다.","5","m³"),("COD 18 mg/L이며 기준 이하다.","18","mg/L"),
])
def test_complete_unit_preserves_decimal_comma_linebreak_and_korean_suffix(screen_request,source,value,unit):
    c=candidate(quote=source);c.measurements=[Measurement(**measurement(quote=source,value=value,unit=unit))]
    result=engine.validate_candidates([c],screen_request,[source])
    assert result[0].measurements[0].unit==unit


@pytest.mark.parametrize("page,quote,claimed,value,unit", [
    ("Temperature −18 °C", "Temperature −18 °C", "Temperature −18 °C", "18", "°C"),
    ("Temperature −18 °C", "18 °C", "18 °C", "18", "°C"),
    ("Volume 1 000 m³", "Volume 1 000 m³", "000 m³", "0", "m³"),
    ("Volume 1\n  000 m³", "Volume 1\n  000 m³", "000 m³", "0", "m³"),
    ("Volume 1/2 m³", "Volume 1/2 m³", "2 m³", "2", "m³"),
    ("COD 18 mg/L", "COD 18 mg", "18 mg", "18", "mg"),
    ("Volume 1–2 m³", "Volume 1–2 m³", "2 m³", "2", "m³"),
    ("Volume 1 -2 m³", "Volume 1 -2 m³", "-2 m³", "-2", "m³"),
    ("Volume 1 to 2 m³", "Volume 1 to 2 m³", "2 m³", "2", "m³"),
    ("Volume 3 × 10^2 m³", "Volume 3 × 10^2 m³", "2 m³", "2", "m³"),
    ("Temperature ±18 °C", "Temperature ±18 °C", "18 °C", "18", "°C"),
])
def test_numeric_fragment_or_cut_quote_cannot_change_original_value(screen_request,page,quote,claimed,value,unit):
    c=candidate(quote=quote)
    c.measurements=[Measurement(**measurement(quote=claimed,value=value,unit=unit))]
    with pytest.raises(engine.AnalysisError,match="UNGROUNDED_MEASUREMENT"):
        engine.validate_candidates([c],screen_request,[page])


@pytest.mark.parametrize("source,value,unit", [
    ("Temperature −18 °C", "-18", "°C"), ("Volume 1 000 m³", "1000", "m³"),
    ("Volume .5 m³", "0.5", "m³"), ("Volume 1\u202f000.5 m³", "1000.5", "m³"),
])
def test_numeric_token_keeps_sign_grouping_and_leading_decimal(screen_request,source,value,unit):
    c=candidate(quote=source)
    c.measurements=[Measurement(**measurement(quote=source,value=value,unit=unit))]
    result=engine.validate_candidates([c],screen_request,[source])
    assert result[0].measurements[0].sourceQuote==source


def test_redirect_or_upstream_rejection_is_not_followed(settings, screen_request, monkeypatch):
    response = FakeResponse({})
    response.status_code = 302
    seen = {}
    fake_client(monkeypatch, response, seen)
    with pytest.raises(engine.AnalysisError, match="UPSTREAM_REJECTED"):
        engine.responses_extract(screen_request, ["PDF"], settings)
    assert seen["options"]["follow_redirects"] is False


def test_timeout_does_not_leak_the_key_or_document(settings, screen_request, monkeypatch):
    class FailingClient:
        def __init__(self, **kwargs): pass
        async def __aenter__(self): raise engine.httpx2.TimeoutException("fixture-key: secret document")
        async def __aexit__(self, *args): pass
    monkeypatch.setattr(engine.httpx2, "AsyncClient", FailingClient)
    with pytest.raises(engine.AnalysisError, match="ANALYSIS_TIMEOUT") as caught:
        engine.responses_extract(screen_request, ["private PDF"], settings)
    assert "secret" not in str(caught.value) and "fixture-key" not in str(caught.value)


@pytest.mark.parametrize("trickle",[False,True])
def test_gms_whole_response_deadline_closes_stream(settings,monkeypatch,trickle):
    import asyncio,time
    closed=[]
    class SlowResponse(FakeResponse):
        async def __aexit__(self,*args): closed.append(True)
        async def aiter_bytes(self):
            yield b'{'
            if trickle:
                for _ in range(100):
                    await asyncio.sleep(.01)
                    yield b' '
            else: await asyncio.sleep(2)
    fake_client(monkeypatch,SlowResponse({}),{})
    start=time.monotonic()
    with pytest.raises(engine.AnalysisError,match="ANALYSIS_TIMEOUT"):
        engine.response_json({},replace(settings,analysis_timeout=.06))
    assert time.monotonic()-start<1 and closed==[True]


def test_noise_weighting_unit_is_bound_to_the_original_value(screen_request):
    quote = "야간 소음 측정값은 49 dB(A)다."
    c = candidate(quote)
    c.measurements = [Measurement(**measurement(quote=quote, value="49", unit="dB(A)"))]
    assert engine.validate_candidates([c], screen_request, [quote])[0].measurements[0].unit == "dB(A)"


def test_invalid_scalar_is_rejected_while_grounded_source_is_retained(screen_request):
    quote = "Water 82,000 m³"
    c = candidate(quote)
    c.measurements = [Measurement(**measurement(quote=quote, value="83000"))]
    grounded, regions, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT"
    assert grounded.quote == quote and grounded.measurements == [] and regions == []


def test_wrong_metric_is_removed_without_discarding_other_grounded_measurements(screen_request):
    quote = "방류수 BOD 1 mg/L; SS 2 mg/L."
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement("BOD 1 mg/L", "1", "mg/L"), "metric": "BOD"}),
                      Measurement(**{**measurement("BOD 1 mg/L", "1", "mg/L"), "metric": "SS"}),
                      Measurement(**{**measurement("SS 2 mg/L", "2", "mg/L"), "metric": "SS"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.quote == quote
    assert [(m.metric, m.value) for m in actual.measurements] == [("BOD", "1"), ("SS", "2")]


def test_unproven_period_and_scope_are_cleared_but_source_and_value_are_retained(screen_request):
    quote = "시설A 2024년 1분기~2024년 2분기 방류수 BOD 1 mg/L."
    c = candidate(quote)
    c.period, c.scope = "2099년", "가상의 다른 시설"
    c.measurements = [Measurement(**{**measurement("BOD 1 mg/L", "1", "mg/L"), "metric": "BOD",
                                    "period": "2099년", "scope": "가상의 다른 시설"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.quote == quote
    assert actual.period is None and actual.scope is None
    assert actual.measurements[0].value == "1"
    assert actual.measurements[0].period is None and actual.measurements[0].scope is None


@pytest.mark.parametrize("source_metric,claimed_metric", [
    ("BOD", "생물화학적 산소 요구량"), ("생물화학적 산소 요구량", "BOD"),
    ("SS", "부유물질"), ("COD", "화학적 산소 요구량"),
])
def test_metric_alias_and_normalized_period_keep_genuine_source_fields(screen_request, source_metric, claimed_metric):
    quote = f"시설A 2024년 1분기~2024년 2분기 방류수 {source_metric} 1 mg/L."
    c = candidate(quote)
    c.period, c.scope = "2024 Q1 - 2024 Q2", "시설A"
    c.measurements = [Measurement(**{**measurement(f"{source_metric} 1 mg/L", "1", "mg/L"),
                                    "metric": claimed_metric, "period": c.period, "scope": c.scope})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error is None and actual.quote == quote
    assert actual.period == "2024 Q1 - 2024 Q2" and actual.scope == "시설A"
    assert actual.measurements[0].period == actual.period and actual.measurements[0].scope == actual.scope


def test_bod_alias_cannot_be_interpreted_as_cod(screen_request):
    quote = "방류수 생물화학적 산소 요구량 1 mg/L."
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement(quote, "1", "mg/L"), "metric": "COD"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.measurements == []


def test_construction_period_is_not_reused_as_observation_period(screen_request):
    quote = ("공사기간(2020년 1분기~2028년 2분기)\n"
             "조사기간 2024년 1분기~2024년 2분기\n방류수 BOD 1 mg/L.")
    c = candidate(quote)
    c.period = "2020년 1분기~2028년 2분기"
    c.measurements = [Measurement(**{**measurement("BOD 1 mg/L", "1", "mg/L"), "metric": "BOD", "period": c.period})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.period is None
    assert actual.measurements[0].value == "1" and actual.measurements[0].period is None


def test_other_period_and_facility_in_same_quote_cannot_supply_measurement_metadata(screen_request):
    quote = "시설A 2024년 연간 Water 1 m³. 시설B 2025년 연간 Water 2 m³."
    c = candidate(quote)
    c.scope = "시설B"
    c.measurements = [Measurement(**{**measurement("Water 1 m³", "1", "m³"), "metric": "water",
                                    "period": "2025년 연간", "scope": "시설B"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.scope is None
    assert actual.measurements[0].period is None and actual.measurements[0].scope is None


def test_measurement_label_outside_its_short_source_quote_is_bound_in_same_source_line(screen_request):
    quote = "Measured COD 4 mg/L."
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement("4 mg/L", "4", "mg/L"), "metric": "COD"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error is None and actual.measurements[0].metric == "COD"


@pytest.mark.parametrize("facility", ["Site", "Plant", "Facility"])
@pytest.mark.parametrize("broad_quote", [False, True])
def test_other_english_facility_cannot_be_shared_with_a_different_measurement(screen_request, facility, broad_quote):
    quote = f"{facility} A: BOD 1 mg/L.\n{facility} B: BOD 2 mg/L."
    c = candidate(quote)
    c.scope = f"{facility} A"
    source = quote if broad_quote else f"{facility} B: BOD 2 mg/L"
    c.measurements = [Measurement(**{**measurement(source, "2", "mg/L"), "metric": "BOD", "scope": c.scope})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.scope is None
    assert actual.quote == quote and actual.measurements[0].value == "2"
    assert actual.measurements[0].scope is None


@pytest.mark.parametrize("facility", ["Site A", "Plant A", "Facility A", "SiteA", "Facility2"])
def test_single_english_facility_scope_is_preserved(screen_request, facility):
    quote = f"{facility}: BOD 1 mg/L."
    c = candidate(quote)
    c.scope = facility
    c.measurements = [Measurement(**{**measurement("BOD 1 mg/L", "1", "mg/L"), "metric": "BOD", "scope": facility})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error is None and actual.scope == facility and actual.measurements[0].scope == facility


def test_matching_second_facility_measurement_scope_remains_valid_in_a_broad_quote(screen_request):
    quote = "Site A: BOD 1 mg/L.\nSite B: BOD 2 mg/L."
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement(quote, "2", "mg/L"), "metric": "BOD", "scope": "Site B"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error is None and actual.measurements[0].scope == "Site B"


@pytest.mark.parametrize("blank", [" ", "\t\r\n"])
def test_whitespace_scope_is_cleared_instead_of_matching_every_source_position(screen_request, blank):
    quote = "Site A: BOD 1 mg/L."
    c = candidate(quote)
    c.scope = blank
    c.measurements = [Measurement(**{**measurement("BOD 1 mg/L", "1", "mg/L"), "metric": "BOD", "scope": blank})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.scope is None and actual.measurements[0].scope is None


@pytest.mark.parametrize("claimed_year,valid", [(2024, False), (2025, True)])
def test_equal_values_of_other_metrics_cannot_supply_a_measurement_period(screen_request, claimed_year, valid):
    quote = ("2024년 1분기~2024년 2분기\n방류수 BOD 1 mg/L\n"
             "2025년 1분기~2025년 2분기\nSS 1 mg/L")
    c = candidate(quote)
    c.period = f"{claimed_year} Q1 - {claimed_year} Q2"
    c.measurements = [Measurement(**{**measurement(quote, "1", "mg/L"), "metric": "SS", "period": c.period})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert actual.measurements[0].metric == "SS" and actual.measurements[0].value == "1"
    if valid:
        assert error is None and actual.period == c.period and actual.measurements[0].period == c.period
    else:
        assert error == "UNGROUNDED_MEASUREMENT" and actual.period is None and actual.measurements[0].period is None


def test_actual_measurements_in_different_periods_do_not_acquire_one_shared_period(screen_request):
    quote = ("2024년 1분기~2024년 2분기\n방류수 BOD 1 mg/L\n"
             "2025년 1분기~2025년 2분기\nSS 1 mg/L")
    c = candidate(quote)
    c.period = "2024년 1분기~2024년 2분기"
    c.measurements = [Measurement(**{**measurement("BOD 1 mg/L", "1", "mg/L"), "metric": "BOD", "period": c.period}),
                      Measurement(**{**measurement("SS 1 mg/L", "1", "mg/L"), "metric": "SS",
                                      "period": "2025년 1분기~2025년 2분기"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.period is None
    assert [m.period for m in actual.measurements] == ["2024년 1분기~2024년 2분기", "2025년 1분기~2025년 2분기"]


def test_baseline_and_target_periods_remain_separate_without_invalidating_their_source_summary(screen_request):
    quote = ("2024년 1분기~2024년 2분기 기준 Water 1 m³.\n"
             "2025년 1분기~2025년 2분기 목표 Water 2 m³.")
    c = candidate(quote)
    c.period = "기준연도 2024년 1분기~2024년 2분기; 목표연도 2025년 1분기~2025년 2분기"
    c.measurements = [Measurement(**{**measurement("Water 1 m³", "1", "m³", "BASELINE"),
                                      "period": "2024년 1분기~2024년 2분기"}),
                      Measurement(**{**measurement("Water 2 m³", "2", "m³", "TARGET"),
                                      "period": "2025년 1분기~2025년 2분기"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error is None and actual.period == c.period
    assert [(m.kind, m.period) for m in actual.measurements] == [
        ("BASELINE", "2024년 1분기~2024년 2분기"), ("TARGET", "2025년 1분기~2025년 2분기")]

@pytest.mark.parametrize("label", ["법정기준", "허용기준", "관리기준", "기준", "목표", "목표값", "기준연도 2024년"])
@pytest.mark.parametrize("short_quote", [False, True])
def test_reference_scalar_cannot_become_actual_measurement(screen_request, label, short_quote):
    quote = f"방류수 BOD {label} 10 mg/L"
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement("10 mg/L" if short_quote else quote, "10", "mg/L"),
                                    "metric": "BOD"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.quote == quote
    assert actual.measurements == []


@pytest.mark.parametrize("quote,kind", [
    ("방류수 BOD 10 mg/L로 법정기준 이하로 측정되었다.", "ACTUAL"),
    ("방류수 BOD는 법정기준 이하로 측정된 10 mg/L이다.", "ACTUAL"),
    ("방류수 BOD 측정값 10 mg/L이며 기준 이하다.", "ACTUAL"),
    ("방류수 BOD 기준연도 2024년 10 mg/L", "BASELINE"),
    ("방류수 BOD 기준실적 10 mg/L", "BASELINE"),
    ("방류수 BOD 목표값 10 mg/L", "TARGET"),
    ("방류수 BOD 10 mg/L (목표값)", "TARGET"),
])
def test_correct_scalar_kinds_and_measurements_below_standard_are_preserved(screen_request, quote, kind):
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement("10 mg/L", "10", "mg/L", kind), "metric": "BOD"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error is None and actual.measurements[0].kind == kind
    assert actual.measurements[0].value == "10"


@pytest.mark.parametrize("suffix", ["(기준)", "(법정기준)", "(목표)", "는 목표값이다."])
def test_reference_scalar_suffix_cannot_become_actual_measurement(screen_request, suffix):
    quote = "방류수 BOD 10 mg/L" + suffix
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement("10 mg/L", "10", "mg/L"), "metric": "BOD"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.measurements == []
    assert actual.quote == quote


@pytest.mark.parametrize("next_period", ["3분기~4분기", "3~4분기", "하반기", "7월~9월", "7~9월", "Q3-Q4"])
def test_yearless_new_period_does_not_inherit_previous_measurement_period(screen_request, next_period):
    previous = "2024년 1분기~2024년 2분기"
    quote = f"{previous}\n방류수 BOD 1 mg/L\n{next_period}\nSS 2 mg/L"
    c = candidate(quote)
    c.period = previous
    c.measurements = [Measurement(**{**measurement("SS 2 mg/L", "2", "mg/L"), "metric": "SS", "period": previous})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.period is None
    assert actual.measurements[0].period is None and actual.measurements[0].value == "2"


def test_explicit_yearless_measurement_period_is_preserved_without_inventing_a_year(screen_request):
    previous = "2024년 1분기~2024년 2분기"
    current = "3분기~4분기"
    quote = f"{previous}\n방류수 BOD 1 mg/L\n{current}\nSS 2 mg/L"
    c = candidate(quote)
    c.period = current
    c.measurements = [Measurement(**{**measurement("SS 2 mg/L", "2", "mg/L"), "metric": "SS", "period": current})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error is None and actual.period == current and actual.measurements[0].period == current

@pytest.mark.parametrize("quote,metric,value", [
    ("방류수 BOD 법정기준 10 mg/L\nSS 5 mg/L", "SS", "5"),
    ("방류수 BOD 5 mg/L 목표값 10 mg/L", "BOD", "5"),
    ("방류수 BOD 5 mg/L(법정기준 10 mg/L)", "BOD", "5"),
])
def test_reference_for_a_different_number_does_not_hide_an_actual_scalar(screen_request, quote, metric, value):
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement(f"{value} mg/L", value, "mg/L"), "metric": metric})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error is None and actual.measurements[0].value == value


def test_standalone_standard_header_still_applies_to_later_measurement_rows(screen_request):
    quote = "방류수 법정기준\nBOD 10 mg/L\nSS 5 mg/L"
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement("SS 5 mg/L", "5", "mg/L"), "metric": "SS"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.measurements == []

@pytest.mark.parametrize("previous,current", [("상반기", "하반기"), ("1~2분기", "3~4분기"), ("1~3월", "7~9월")])
def test_yearless_claim_also_stops_at_a_later_period_header(screen_request, previous, current):
    quote = f"{previous}\n방류수 BOD 1 mg/L\n{current}\nSS 2 mg/L"
    c = candidate(quote)
    c.period = previous
    c.measurements = [Measurement(**{**measurement("SS 2 mg/L", "2", "mg/L"), "metric": "SS", "period": previous})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.period is None
    assert actual.measurements[0].period is None and actual.measurements[0].value == "2"

@pytest.mark.parametrize("quote,kind", [
    ("방류수 BOD 법정기준 10 mg/L", "BASELINE"),
    ("방류수 BOD 법정기준 10 mg/L", "TARGET"),
    ("방류수 BOD 목표값 10 mg/L", "BASELINE"),
    ("방류수 BOD 기준연도 2024년 10 mg/L", "TARGET"),
    ("방류수 BOD 측정값 10 mg/L", "TARGET"),
])
def test_explicit_scalar_kind_cannot_be_relabelled_as_another_kind(screen_request, quote, kind):
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement("10 mg/L", "10", "mg/L", kind), "metric": "BOD"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.quote == quote and actual.measurements == []


def test_same_value_in_a_standard_cannot_supply_actual_measurement_metadata(screen_request):
    quote = ("시설A 2024년 1분기~2024년 2분기 방류수 BOD 법정기준 10 mg/L\n"
             "시설B 2025년 1분기~2025년 2분기 방류수 BOD 측정값 10 mg/L")
    c = candidate(quote)
    c.period = "2024년 1분기~2024년 2분기"
    c.measurements = [Measurement(**{**measurement(quote, "10", "mg/L"), "metric": "BOD",
                                    "period": c.period, "scope": "시설A"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.period is None
    assert actual.measurements[0].period is None and actual.measurements[0].scope is None
    assert actual.measurements[0].kind == "ACTUAL" and actual.measurements[0].value == "10"

@pytest.mark.parametrize("quote", ["방류수 BOD 기준은 10 mg/L", "방류수 BOD 기준이 10 mg/L이다.",
                                    "방류수 BOD 10 mg/L는 기준이다.", "방류수 BOD 10 mg/L(기준입니다)"])
def test_bare_standard_with_particles_or_copula_cannot_become_actual(screen_request, quote):
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement("10 mg/L", "10", "mg/L"), "metric": "BOD"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error == "UNGROUNDED_MEASUREMENT" and actual.quote == quote and actual.measurements == []

@pytest.mark.parametrize("quote", ["방류수 BOD 10 mg/L를 목표로 설정하였다.", "방류수 BOD 10 mg/L로 목표를 설정하였다."])
@pytest.mark.parametrize("kind,valid", [("ACTUAL", False), ("TARGET", True)])
def test_target_after_object_or_instrumental_particle_keeps_its_kind(screen_request, quote, kind, valid):
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement("10 mg/L", "10", "mg/L", kind), "metric": "BOD"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    if valid:
        assert error is None and actual.measurements[0].kind == "TARGET"
    else:
        assert error == "UNGROUNDED_MEASUREMENT" and actual.measurements == []
    assert actual.quote == quote


def test_instrumental_particle_before_measured_value_does_not_make_a_target(screen_request):
    quote = "방류수 BOD 10 mg/L로 측정하였다."
    c = candidate(quote)
    c.measurements = [Measurement(**{**measurement("10 mg/L", "10", "mg/L"), "metric": "BOD"})]
    actual, _, error = engine.grounded_candidate(c, screen_request, [quote], {}, 1, set(), {})
    assert error is None and actual.measurements[0].kind == "ACTUAL"

@pytest.mark.parametrize("source_value,value", [
    ("1000", "1000"), ("10000", "10000"), ("1,000", "1000"),
    ("1000.25", "1000.25"), ("10,000.25", "10000.25"), ("2025", "2025"),
])
def test_large_preceding_measurement_is_not_a_new_period(screen_request, source_value, value):
    period = "2024년 1분기~2024년 2분기"
    first_row = f"방류수 BOD {source_value} mg/L"
    second_row = "SS 2 mg/L"
    quote = f"{period}\n{first_row}\n{second_row}"
    item = candidate(quote)
    item.period = period
    item.measurements = [Measurement(**{**measurement(row, number, "mg/L"), "metric": metric, "period": period})
                         for row, number, metric in [(first_row, value, "BOD"), (second_row, "2", "SS")]]

    actual, _, error = engine.grounded_candidate(item, screen_request, [quote], {}, 1, set(), {})

    assert error is None and actual.quote == quote and actual.period == period
    assert [(entry.metric, entry.value, entry.period) for entry in actual.measurements] == [
        ("BOD", value, period), ("SS", "2", period)]


@pytest.mark.parametrize("new_period", ["2025", "2025년", "2025.07.01", "2025-07-01", "2025/07/01",
                                        "3분기", "하반기", "Q3", "7월", "2025\n주간 소음",
                                        "2025\n개선 조치", "2025\n종류별 조사", "2025\n종 다양성"])
def test_real_period_heading_still_clears_only_subsequent_measurement_period(screen_request, new_period):
    period = "2024년 1분기~2024년 2분기"
    quote = f"{period}\n방류수 BOD 1 mg/L\n{new_period}\nSS 2 mg/L"
    item = candidate(quote)
    item.period = period
    item.measurements = [Measurement(**{**measurement(row, value, "mg/L"), "metric": metric, "period": period})
                         for row, value, metric in [("BOD 1 mg/L", "1", "BOD"), ("SS 2 mg/L", "2", "SS")]]

    actual, _, error = engine.grounded_candidate(item, screen_request, [quote], {}, 1, set(), {})

    assert error == "UNGROUNDED_MEASUREMENT" and actual.quote == quote and actual.period is None
    assert [(entry.metric, entry.value, entry.period) for entry in actual.measurements] == [
        ("BOD", "1", period), ("SS", "2", None)]
