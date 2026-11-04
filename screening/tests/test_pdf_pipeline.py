from pathlib import Path

import pytest
from pypdf import PdfWriter

from app import pdf_screen as engine
from app.config import Settings
from app.pdf_models import (
    AnalysisUnit, Candidate, Extraction, Indicator, Measurement, Resume, ScreenCandidate, ScreenRequest, ScreenResponse, VisualEvidence,
)
from app.pdf_ocr import TextBlock
from app import pdf_vision


@pytest.fixture
def pipeline(monkeypatch, tmp_path):
    def prepare(pages, indicator_count=1):
        path = tmp_path / "synthetic.pdf"
        writer = PdfWriter()
        for _ in pages:
            writer.add_blank_page(100, 100)
        writer.write(path)
        indicators = [
            Indicator(id=index, framework="TEST", code=f"TEST-{index}", name="현장 근거 설명",
                      requirements="원문 근거와 출처", inputType="text", siteScoped=False)
            for index in range(1, indicator_count + 1)
        ]
        req = ScreenRequest(filePath=str(path), fileName=path.name, indicators=indicators)
        settings = Settings("api", tmp_path, "https://example.test/v1", "test-only", "test-model")
        monkeypatch.setattr(engine, "read_pages", lambda req, root: list(pages))
        monkeypatch.setattr(pdf_vision, "check_document_annotations", lambda path, count: None)
        monkeypatch.setattr(pdf_vision, "images_for_pdf", lambda *args, **kwargs: {})
        return req, settings
    return prepare


def candidate(quote, page=1, indicator_id=1, **kwargs):
    return Candidate(indicatorId=indicator_id, page=page, quote=quote, valueText=quote or "이미지 후보",
                     statementKind="DOCUMENTED", period=None, scope=None, measurements=[], **kwargs)


def test_one_bad_candidate_keeps_valid_candidate_and_reports_partial(pipeline, monkeypatch):
    text = "Observed evidence is documented."
    req, settings = pipeline([text])
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: Extraction(candidates=[
        candidate(text), candidate("The source never contained this sentence."),
    ]))

    result = engine.screen_pdf(req, settings)

    assert result.status == "PARTIAL"
    assert [c.quote for c in result.candidates] == [text]
    assert result.errorCode == "UNGROUNDED_CANDIDATE"
    assert len(result.units) == 1
    assert result.units[0].status == "FAILED"
    assert result.units[0].errorCode == "UNGROUNDED_CANDIDATE"


def test_invalid_mapping_link_preserves_grounded_candidate_and_failed_unit(pipeline, monkeypatch):
    import json

    text = "Verified source treatment was performed."
    req, settings = pipeline([text])
    def response(payload, cfg):
        if payload["text"]["format"]["name"] == "pdf_source_facts":
            return json.dumps({"facts": [candidate(text).model_dump(exclude={"indicatorId"})]})
        return json.dumps({"links": [{"factIndex": 0, "indicatorId": 1}, {"factIndex": 999, "indicatorId": 1}]})

    monkeypatch.setattr(engine, "response_json", response)
    result = engine.screen_pdf(req, settings)
    assert result.status == "PARTIAL" and [item.quote for item in result.candidates] == [text]
    assert result.units[0].status == "FAILED" and result.units[0].errorCode == "UNGROUNDED_CANDIDATE"


def test_later_invalid_candidate_does_not_stop_unprocessed_pages(pipeline, monkeypatch):
    pages = [f"Verified source on page {page}." for page in range(1, 22)]
    req, settings = pipeline(pages)
    calls = []

    def extract(req, source, settings, images, *, first_page, fact_cache, ocr_pages, total_deadline):
        calls.append((first_page, len(source)))
        quote = "Invented source." if first_page == 11 else source[0]
        return Extraction(candidates=[candidate(quote, page=first_page)])

    monkeypatch.setattr(engine, "responses_extract", extract)

    result = engine.screen_pdf(req, settings)

    assert result.status == "PARTIAL"
    assert calls == [(1, 10), (11, 10), (21, 1)]
    assert [c.page for c in result.candidates] == [1, 21]
    assert [(u.firstPage, u.lastPage, u.status) for u in result.units] == [
        (1, 10, "SUCCEEDED"), (11, 20, "FAILED"), (21, 21, "SUCCEEDED"),
    ]


def test_resume_retries_only_failed_group_and_preserves_candidate_prefix(pipeline, monkeypatch):
    req, settings = pipeline(["Accepted alpha. Accepted beta."], indicator_count=4)
    first_calls = []

    def first_extract(req, source, settings, images, *, first_page, fact_cache, ocr_pages, total_deadline):
        ids = [item.id for item in req.indicators]
        first_calls.append(ids)
        candidates = [candidate("Accepted alpha.", indicator_id=ids[0])]
        if ids == [4]:
            candidates.append(candidate("Invented source.", indicator_id=4))
        return Extraction(candidates=candidates)

    monkeypatch.setattr(engine, "responses_extract", first_extract)
    original = engine.screen_pdf(req, settings)
    assert original.status == "PARTIAL"
    assert first_calls == [[1, 2, 3], [4]]
    prefix = [item.model_dump() for item in original.candidates]
    resumed = req.model_copy(update={"resume": Resume(candidates=original.candidates, units=original.units)})
    retry_calls = []

    def retry_extract(req, source, settings, images, *, first_page, fact_cache, ocr_pages, total_deadline):
        retry_calls.append([item.id for item in req.indicators])
        return Extraction(candidates=[
            candidate("Accepted alpha.", indicator_id=4),
            candidate("Accepted beta.", indicator_id=4),
        ])

    monkeypatch.setattr(engine, "responses_extract", retry_extract)
    result = engine.screen_pdf(resumed, settings)

    assert result.status == "SUCCEEDED"
    assert retry_calls == [[4]]
    assert [item.model_dump() for item in result.candidates[:len(prefix)]] == prefix
    assert len(result.candidates) == len(prefix) + 1
    assert result.candidates[-1].quote == "Accepted beta."
    assert all(unit.status == "SUCCEEDED" for unit in result.units)
    assert [item.model_dump() for item in original.candidates] == prefix


@pytest.mark.parametrize("completed_first_half", [False, True])
def test_resume_replaces_timed_out_parent_unit_when_rendering_splits_pages(pipeline, monkeypatch, completed_first_half):
    pages = [f"Verified page {page}." for page in range(1, 11)]
    req, settings = pipeline(pages)
    req.resume = Resume(candidates=[], units=[
        AnalysisUnit(firstPage=1, lastPage=10, indicatorIds=[1], status="FAILED", errorCode="ANALYSIS_TIMEOUT"),
    ])
    if completed_first_half:
        req.resume.units.append(AnalysisUnit(firstPage=1, lastPage=5, indicatorIds=[1], status="SUCCEEDED", errorCode=None))

    def split(path, source, first_page):
        yield first_page, source[:5], {}
        yield first_page + 5, source[5:], {}

    calls = []
    def extract(req, source, settings, images, **kwargs):
        calls.append(kwargs["first_page"])
        return Extraction(candidates=[candidate(source[0], page=kwargs["first_page"])])

    monkeypatch.setattr(engine, "analysis_batches", split)
    monkeypatch.setattr(engine, "responses_extract", extract)

    result = engine.screen_pdf(req, settings)

    assert result.status == "SUCCEEDED"
    assert calls == ([6] if completed_first_half else [1, 6])
    assert [(unit.firstPage, unit.lastPage, unit.status) for unit in result.units] == [
        (1, 5, "SUCCEEDED"), (6, 10, "SUCCEEDED"),
    ]


def test_indicator_groups_share_fact_cache_but_not_mapping_scope(pipeline, monkeypatch):
    req, settings = pipeline(["Verified source."], indicator_count=7)
    calls = []
    caches = []

    def extract(req, source, settings, images, *, first_page, fact_cache, ocr_pages, total_deadline):
        calls.append([item.id for item in req.indicators])
        caches.append(fact_cache)
        fact_cache.setdefault("source-facts", "one extraction")
        return Extraction(candidates=[])

    monkeypatch.setattr(engine, "responses_extract", extract)
    result = engine.screen_pdf(req, settings)

    assert result.status == "NO_EVIDENCE"
    assert calls == [[1, 2, 3], [4, 5, 6], [7]]
    assert all(cache is caches[0] for cache in caches)
    assert [unit.indicatorIds for unit in result.units] == calls


def prepare_ocr(monkeypatch, text):
    block = TextBlock(text=text, region=(0.10, 0.20, 0.70, 0.24), confidence=0.95)

    def sources(req, root, native, images, first_page, cache, deadline):
        cache[first_page] = [block]
        return [text], {first_page}, []

    monkeypatch.setattr(pdf_vision, "images_for_pdf", lambda *args, **kwargs: {1: b"synthetic-image"})
    monkeypatch.setattr(engine, "prepared_sources", sources)
    return block


def test_server_ocr_origin_and_coordinates_are_preserved_for_text_candidate(pipeline, monkeypatch):
    req, settings = pipeline([""])
    block = prepare_ocr(monkeypatch, "Measured COD 4 mg/L.")
    measured = Measurement(sourceQuote="4 mg/L", metric="COD", value="4", unit="mg/L", period=None, scope=None,
                           kind="ACTUAL", aggregation=None)
    item = candidate(block.text)
    item.measurements = [measured]
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: Extraction(candidates=[item]))

    result = engine.screen_pdf(req, settings)

    assert result.status == "SUCCEEDED"
    assert result.candidates[0].evidenceType == "OCR"
    assert result.candidates[0].quote == block.text
    assert result.candidates[0].ocrRegions == [block.region]
    assert result.candidates[0].measurements[0].value == "4"
    assert item.evidenceType == "TEXT"


@pytest.mark.parametrize("confidence", [.50, .99])
def test_screen_http_never_confirms_facility_a_with_facility_b_range(pipeline, monkeypatch, confidence):
    from fastapi.testclient import TestClient
    from app import main

    req, settings = pipeline([""])
    blocks = [TextBlock(text=text, region=(.2, top, .8, top+.012), confidence=score)
              for text, top, score in [
                  ("A 사업장 방류수질", .10, .99), ("2024년 1분기~2024년 2분기", .12, .99),
                  ("BOD:1~3mg/L", .14, confidence),
                  ("B 사업장 방류수질", .50, .99), ("2024년 1분기~2024년 2분기", .52, .99),
                  ("BOD:1~3mg/L", .54, .99)]]
    text = "\n".join(block.text for block in blocks)
    quote = "\n".join(block.text for block in blocks[:3])
    item = candidate(quote)
    item.scope = "A 사업장"
    def sources(req, root, native, images, first_page, cache, deadline):
        cache[1] = blocks
        return [text], {1}, []
    monkeypatch.setattr(pdf_vision, "images_for_pdf", lambda *args, **kwargs: {1: b"synthetic-image"})
    monkeypatch.setattr(engine, "prepared_sources", sources)
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: Extraction(candidates=[item]))
    monkeypatch.setattr(main, "load_settings", lambda: settings)

    with TestClient(main.app) as client:
        response = client.post("/screen", json=req.model_dump(mode="json"))

    assert response.status_code == 200
    result = next(c for c in response.json()["candidates"] if c["scope"] == "A 사업장")
    assert result["ocrRegions"] == [list(block.region) for block in blocks[:3]]
    actual = result["visualRanges"][0]
    assert actual["status"] == ("REVIEW_REQUIRED" if confidence < .8 else "OCR_MATCHED")
    assert actual["region"] == (None if confidence < .8 else list(blocks[2].region))


def test_typo_in_ocr_quote_is_rejected_without_relabeling_the_source(pipeline, monkeypatch):
    req, settings = pipeline([""])
    prepare_ocr(monkeypatch, "Measured COD 4 mg/L.")
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: Extraction(candidates=[
        candidate("Measured COD 5 mg/L."),
    ]))

    result = engine.screen_pdf(req, settings)

    assert result.status == "FAILED"
    assert result.candidates == []
    assert result.units[0].status == "FAILED"
    assert result.units[0].errorCode == "UNGROUNDED_CANDIDATE"


def test_ocr_unavailable_keeps_image_candidate_and_failure_state(pipeline, monkeypatch):
    req, settings = pipeline([""])
    monkeypatch.setattr(pdf_vision, "images_for_pdf", lambda *args, **kwargs: {1: b"synthetic-image"})
    monkeypatch.setattr(engine, "prepared_sources",
                        lambda req, root, native, images, first_page, cache, deadline: (native, set(), ["OCR_UNAVAILABLE"]))
    item = Candidate(indicatorId=1, page=1, quote="", valueText="Visible facility", statementKind="UNCLEAR",
                     period=None, scope=None, measurements=[], evidenceType="IMAGE",
                     visualEvidence=[VisualEvidence(page=1, observation="Facility is visible.", transcribedText=None)])
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: Extraction(candidates=[item]))

    result = engine.screen_pdf(req, settings)

    assert result.status == "PARTIAL"
    assert len(result.candidates) == 1 and result.candidates[0].evidenceType == "IMAGE"
    assert result.units[0].errorCode == "OCR_UNAVAILABLE"


@pytest.mark.parametrize("code", ["UNAPPLIED_REDACTION", "INVALID_PDF", "FILE_UNAVAILABLE"])
def test_fatal_source_error_clears_resumed_candidates(pipeline, monkeypatch, code):
    text = "Previously verified source."
    req, settings = pipeline([text])
    previous = ScreenCandidate(**candidate(text).model_dump())
    resumed = req.model_copy(update={"resume": Resume(candidates=[previous], units=[
        AnalysisUnit(firstPage=1, lastPage=1, indicatorIds=[1], status="SUCCEEDED", errorCode=None),
    ])})

    def fail(path, page_count):
        raise engine.AnalysisError(code)

    monkeypatch.setattr(pdf_vision, "check_document_annotations", fail)
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: pytest.fail("fatal source reached extraction"))

    result = engine.screen_pdf(resumed, settings)

    assert result.status == "INVALID_FILE"
    assert result.errorCode == code and result.candidates == [] and result.units == []
    assert resumed.resume.candidates == [previous]


def test_later_fatal_source_failure_clears_previously_accepted_candidates(pipeline, monkeypatch):
    pages = [f"Source page {page}." for page in range(1, 12)]
    req, settings = pipeline(pages)

    def sources(req, root, native, images, first_page, cache, deadline):
        return native, set(), ["FILE_UNAVAILABLE"] if first_page == 11 else []

    monkeypatch.setattr(engine, "prepared_sources", sources)
    monkeypatch.setattr(engine, "responses_extract", lambda req, source, settings, images, **kwargs:
                        Extraction(candidates=[candidate(source[0], page=kwargs["first_page"])]))

    result = engine.screen_pdf(req, settings)

    assert result.status == "INVALID_FILE" and result.errorCode == "FILE_UNAVAILABLE"
    assert result.candidates == [] and result.units == []


@pytest.mark.parametrize("model_error", [None, "ANALYZER_UNAVAILABLE"])
def test_ocr_water_ranges_survive_missing_or_failed_model_mapping_with_multiple_indicators(pipeline, monkeypatch, model_error):
    from decimal import Decimal

    req, settings = pipeline([""])
    req = req.model_copy(update={"indicators": [
        Indicator(id=1, framework="TNFD", code="TNFD-C2.1-1", name="폐수 배출량·오염물질 농도",
                  requirements="폐수 배출량(m³), 주요 오염물질 농도와 배출수 온도",
                  inputType="number", siteScoped=False),
        Indicator(id=2, framework="TNFD", code="TNFD-C2.4-1", name="대기오염물질 종류별 배출량",
                  requirements="대기오염물질 배출량(톤)", inputType="number", siteScoped=False),
    ]})
    blocks = [
        TextBlock(text="오수처리시설 방류수질", region=(0.20, 0.10, 0.60, 0.115), confidence=0.98),
        TextBlock(text="공사시 3단계(2018년 1분기 ~ 2028년 2분기)",
                  region=(0.20, 0.12, 0.70, 0.135), confidence=0.98),
        TextBlock(text="2024년 1분기 ~ 2025년 2분기", region=(0.20, 0.14, 0.65, 0.155), confidence=0.98),
        TextBlock(text="BOD: 1.20 ~ 4.50 mg/L", region=(0.20, 0.16, 0.55, 0.175), confidence=0.98),
        TextBlock(text="SS: 2 ~ 6 mg/L", region=(0.20, 0.18, 0.50, 0.195), confidence=0.98),
    ]
    text = "\n".join(block.text for block in blocks)

    def sources(req, root, native, images, first_page, cache, deadline):
        cache[1] = blocks
        return [text], {1}, []

    model_calls = []
    def extract(req, pages, settings, images, **kwargs):
        model_calls.append([item.id for item in req.indicators])
        if model_error:
            raise engine.AnalysisError(model_error)
        return Extraction(candidates=[])

    monkeypatch.setattr(pdf_vision, "images_for_pdf", lambda *args, **kwargs: {1: b"synthetic-image"})
    monkeypatch.setattr(engine, "prepared_sources", sources)
    monkeypatch.setattr(engine, "responses_extract", extract)

    result = engine.screen_pdf(req, settings)

    assert result.status == ("PARTIAL" if model_error else "SUCCEEDED")
    assert result.errorCode == model_error
    assert model_calls == [[1, 2]]
    assert result.candidates and {item.indicatorId for item in result.candidates} == {1}
    assert all(item.evidenceType == "OCR" for item in result.candidates)
    ranges = {item.metric: item for candidate in result.candidates for item in candidate.visualRanges}
    assert set(ranges) == {"BOD", "SS"}
    assert ranges["BOD"].lowerBound == Decimal("1.20") and ranges["BOD"].upperBound == Decimal("4.50")
    assert ranges["SS"].lowerBound == Decimal("2") and ranges["SS"].upperBound == Decimal("6")
    assert all(item.status == "OCR_MATCHED" and item.unit == "mg/L"
               and item.period == "2024년 1분기 ~ 2025년 2분기" and item.page == 1 for item in ranges.values())
    assert ranges["BOD"].region == blocks[3].region
    assert ranges["SS"].region == blocks[4].region


def test_explicit_retries_progress_through_timeout_pages_before_rejected_prefix(pipeline, monkeypatch):
    pages = [f"Verified source page {page}." for page in range(1, 22)]
    req, settings = pipeline(pages)
    clock = [0.0]
    calls = []
    monkeypatch.setattr(engine, "monotonic", lambda: clock[0])
    monkeypatch.setattr(engine, "MAX_ANALYSIS_SECONDS", 5)

    def extract(req, source, settings, images, *, first_page, **kwargs):
        calls.append(first_page)
        clock[0] = 6.0
        found = [candidate(source[0], page=first_page)]
        if first_page == 1:
            found.append(candidate("An invented quote.", page=1))
        return Extraction(candidates=found)

    monkeypatch.setattr(engine, "responses_extract", extract)
    initial = engine.screen_pdf(req, settings)
    assert calls == [1] and initial.status == "PARTIAL"
    assert [(u.firstPage, u.errorCode) for u in initial.units] == [
        (1, "UNGROUNDED_CANDIDATE"), (11, "ANALYSIS_TIMEOUT"), (21, "ANALYSIS_TIMEOUT"),
    ]
    prefix = [c.model_dump() for c in initial.candidates]

    clock[0] = 0
    calls.clear()
    retry = req.model_copy(update={"resume": Resume(candidates=initial.candidates, units=initial.units)})
    second = engine.screen_pdf(retry, settings)
    assert calls == [11]
    assert [c.model_dump() for c in second.candidates[:len(prefix)]] == prefix
    assert [c.page for c in second.candidates] == [1, 11]
    assert second.units[0].errorCode == "UNGROUNDED_CANDIDATE"
    assert second.units[1].status == "SUCCEEDED"
    assert second.units[2].errorCode == "ANALYSIS_TIMEOUT"

    clock[0] = 0
    calls.clear()
    retry = req.model_copy(update={"resume": Resume(candidates=second.candidates, units=second.units)})
    third = engine.screen_pdf(retry, settings)
    assert calls == [21]
    assert third.candidates[:len(second.candidates)] == second.candidates
    assert [c.page for c in third.candidates] == [1, 11, 21]
    assert third.units[0].errorCode == "UNGROUNDED_CANDIDATE"
    assert third.units[1] == second.units[1] and third.units[2].status == "SUCCEEDED"


def test_timeout_indicator_group_precedes_rejected_group_on_same_source_pages(pipeline, monkeypatch):
    req, settings = pipeline(["Verified source."], indicator_count=4)
    clock = [0.0]
    calls = []
    monkeypatch.setattr(engine, "monotonic", lambda: clock[0])
    monkeypatch.setattr(engine, "MAX_ANALYSIS_SECONDS", 5)

    def extract(req, source, settings, images, **kwargs):
        ids = [item.id for item in req.indicators]
        calls.append(ids)
        clock[0] = 6.0
        found = [candidate(source[0], indicator_id=ids[0])]
        if ids == [1, 2, 3]:
            found.append(candidate("An invented quote.", indicator_id=1))
        return Extraction(candidates=found)

    monkeypatch.setattr(engine, "responses_extract", extract)
    initial = engine.screen_pdf(req, settings)
    assert calls == [[1, 2, 3]]
    assert [u.errorCode for u in initial.units] == ["UNGROUNDED_CANDIDATE", "ANALYSIS_TIMEOUT"]

    clock[0] = 0
    calls.clear()
    resumed = req.model_copy(update={"resume": Resume(candidates=initial.candidates, units=initial.units)})
    result = engine.screen_pdf(resumed, settings)
    assert calls == [[4]]
    assert result.candidates[:len(initial.candidates)] == initial.candidates
    assert {c.indicatorId for c in result.candidates} == {1, 4}
    assert result.units[0].errorCode == "UNGROUNDED_CANDIDATE"
    assert result.units[1].status == "SUCCEEDED"


def test_legacy_timeout_retries_advance_after_repeated_upstream_timeouts(pipeline, monkeypatch):
    pages = [f"Verified source page {page}." for page in range(1, 32)]
    req, settings = pipeline(pages)
    completed = AnalysisUnit(firstPage=31, lastPage=31, indicatorIds=[1], status="SUCCEEDED", errorCode=None)
    prefix = ScreenCandidate(**candidate(pages[-1], page=31).model_dump())
    req.resume = Resume(candidates=[prefix], units=[
        *(AnalysisUnit(firstPage=start, lastPage=start + 9, indicatorIds=[1], status="FAILED", errorCode="ANALYSIS_TIMEOUT")
          for start in (1, 11, 21)), completed,
    ])
    clock, calls = [0.0], []
    monkeypatch.setattr(engine, "monotonic", lambda: clock[0])
    monkeypatch.setattr(engine, "MAX_ANALYSIS_SECONDS", 100)
    def timeout(req, texts, cfg, images, *, first_page, **kwargs):
        calls.append(first_page)
        clock[0] += 100
        raise engine.AnalysisError("ANALYSIS_TIMEOUT")
    monkeypatch.setattr(engine, "responses_extract", timeout)

    for expected in (1, 11, 21):
        clock[0], calls[:] = 0, []
        result = engine.screen_pdf(req, settings)
        assert calls == [expected]
        assert result.status == "PARTIAL" and result.candidates == [prefix] and completed in result.units
        assert next(unit for unit in result.units if unit.firstPage == expected).attempts == 1
        req = req.model_copy(update={"resume": Resume(candidates=result.candidates, units=result.units)})


def test_timeout_indicator_groups_advance_after_repeated_upstream_timeouts(pipeline, monkeypatch):
    req, settings = pipeline(["Verified source."], indicator_count=4)
    req.resume = Resume(candidates=[], units=[
        AnalysisUnit(firstPage=1, lastPage=1, indicatorIds=ids, status="FAILED", errorCode="ANALYSIS_TIMEOUT")
        for ids in ([1, 2, 3], [4])
    ])
    clock, calls = [0.0], []
    monkeypatch.setattr(engine, "monotonic", lambda: clock[0])
    monkeypatch.setattr(engine, "MAX_ANALYSIS_SECONDS", 100)
    def timeout(req, texts, cfg, images, **kwargs):
        calls.append([item.id for item in req.indicators]); clock[0] += 100
        raise engine.AnalysisError("ANALYSIS_TIMEOUT")
    monkeypatch.setattr(engine, "responses_extract", timeout)
    for expected in ([1, 2, 3], [4]):
        clock[0], calls[:] = 0, []
        result = engine.screen_pdf(req, settings)
        assert calls == [expected] and result.status == "FAILED"
        req = req.model_copy(update={"resume": Resume(candidates=result.candidates, units=result.units)})


def test_completed_split_source_is_skipped_before_rendering_on_retry(pipeline, monkeypatch):
    pages = [f"Verified source page {page}." for page in range(1, 22)]
    req, settings = pipeline(pages)
    completed = [AnalysisUnit(firstPage=first, lastPage=last, indicatorIds=[1], status="SUCCEEDED", errorCode=None)
                 for first, last in ((1, 5), (6, 10))]
    prefix = ScreenCandidate(**candidate(pages[0]).model_dump())
    req.resume = Resume(candidates=[prefix], units=[*completed,
        AnalysisUnit(firstPage=11, lastPage=20, indicatorIds=[1], status="FAILED", errorCode="ANALYSIS_TIMEOUT", attempts=1),
        AnalysisUnit(firstPage=21, lastPage=21, indicatorIds=[1], status="FAILED", errorCode="ANALYSIS_TIMEOUT", attempts=1)])
    clock, rendered = [0.0], []
    monkeypatch.setattr(engine, "monotonic", lambda: clock[0])
    monkeypatch.setattr(engine, "MAX_ANALYSIS_SECONDS", 100)
    def render(path, source, first_page):
        rendered.append(first_page)
        assert first_page != 1, "완료된 분할 단위를 다시 렌더링했습니다."
        yield first_page, source, {}
    def timeout(*args, **kwargs):
        clock[0] = 100
        raise engine.AnalysisError("ANALYSIS_TIMEOUT")
    monkeypatch.setattr(engine, "analysis_batches", render)
    monkeypatch.setattr(engine, "responses_extract", timeout)

    result = engine.screen_pdf(req, settings)
    assert rendered == [11] and result.candidates == [prefix]
    assert all(unit in result.units for unit in completed)


def test_full_response_budget_includes_units_and_warnings(pipeline, monkeypatch):
    from fastapi.testclient import TestClient
    from app import main

    pages = [f"검증된 원문 쪽{page}. " + "가나다라마바사아자차" * 178 for page in range(500)]
    req, settings = pipeline(pages, indicator_count=100)
    monkeypatch.setattr(engine, "responses_extract", lambda req, texts, cfg, images, **kwargs:
        Extraction(candidates=[candidate(texts[0], page=kwargs["first_page"], indicator_id=item.id) for item in req.indicators]))

    result = engine.screen_pdf(req, settings)
    assert result.status == "PARTIAL" and result.candidates
    assert len(result.units) == 1700
    assert len(result.model_dump_json().encode("utf-8")) <= engine.MAX_RESPONSE_BYTES
    assert result.errorCode == "RESPONSE_LIMIT"
    assert any(unit.errorCode == "RESPONSE_LIMIT" and unit.status == "FAILED" for unit in result.units)
    monkeypatch.setattr(main, "load_settings", lambda: settings)
    monkeypatch.setattr(main, "screen_pdf", lambda *args: result)
    with TestClient(main.app) as client:
        wire = client.post("/screen", json=req.model_dump(mode="json"))
    assert wire.status_code == 200 and len(wire.content) <= engine.MAX_RESPONSE_BYTES
    assert len(wire.json()["candidates"]) == len(result.candidates)


def test_response_budget_never_trims_previous_candidates_or_completed_units(monkeypatch):
    prefix = ScreenCandidate(**candidate("Previously accepted source.").model_dump())
    completed = AnalysisUnit(firstPage=1, lastPage=1, indicatorIds=[1], status="SUCCEEDED", errorCode=None, attempts=1)
    previous = AnalysisUnit(firstPage=2, lastPage=2, indicatorIds=[1], status="FAILED", errorCode="ANALYSIS_TIMEOUT")
    resume = Resume(candidates=[prefix], units=[completed, previous])
    fresh = [ScreenCandidate(**candidate("가" * 1500, page=page).model_dump()) for page in (2, 3, 4)]
    units = [completed, *(AnalysisUnit(firstPage=page, lastPage=page, indicatorIds=[1], status="SUCCEEDED", errorCode=None, attempts=1)
                          for page in (2, 3, 4))]
    response = ScreenResponse(status="SUCCEEDED", extractor="test", pageCount=4,
                              candidates=[prefix, *fresh], warnings=[], errorCode=None, units=units)
    monkeypatch.setattr(engine, "MAX_RESPONSE_BYTES", 6500)

    result = engine.bounded_response(response, resume)
    assert result.candidates[0] == prefix and len(result.candidates) < 4
    assert completed in result.units and completed == resume.units[0]
    assert result.errorCode == "RESPONSE_LIMIT" and result.status == "PARTIAL"
    assert all(unit.errorCode == "RESPONSE_LIMIT" for unit in result.units if unit.firstPage not in {c.page for c in result.candidates})
    assert len(result.model_dump_json().encode("utf-8")) <= engine.MAX_RESPONSE_BYTES


def test_response_budget_falls_back_to_the_previous_snapshot_if_metadata_grows(monkeypatch):
    prefix = ScreenCandidate(**candidate("Previously accepted source.").model_dump())
    completed = AnalysisUnit(firstPage=1, lastPage=1, indicatorIds=[1], status="SUCCEEDED", errorCode=None)
    previous = AnalysisUnit(firstPage=2, lastPage=2, indicatorIds=[1], status="FAILED", errorCode="ANALYSIS_TIMEOUT")
    resume = Resume(candidates=[prefix], units=[completed, previous])
    response = ScreenResponse(status="PARTIAL", extractor="test", pageCount=80, candidates=[prefix], warnings=[],
        errorCode="ANALYSIS_TIMEOUT", units=[*resume.units, *(AnalysisUnit(firstPage=page, lastPage=page,
            indicatorIds=[1], status="FAILED", errorCode="ANALYSIS_TIMEOUT", attempts=1) for page in range(3, 81))])
    monkeypatch.setattr(engine, "MAX_RESPONSE_BYTES", 2000)

    result = engine.bounded_response(response, resume)
    assert result.candidates == resume.candidates and result.units == resume.units
    assert result.errorCode == "RESPONSE_LIMIT" and "이전 결과" in result.warnings[0]
    assert len(result.model_dump_json().encode("utf-8")) <= engine.MAX_RESPONSE_BYTES

@pytest.mark.parametrize("new_period", ["3분기", "하반기", "Q3"])
def test_screen_http_keeps_yearless_following_period_ranges_unconfirmed(pipeline, monkeypatch, new_period):
    from fastapi.testclient import TestClient
    from app import main

    req, settings = pipeline([""])
    blocks = [TextBlock(text=text, region=(.2, top, .8, top+.012), confidence=.95)
              for text, top in [("방류수질", .10), ("2024년 1분기~2025년 2분기", .12),
                                ("BOD:1~3mg/L", .14), (new_period, .16), ("SS:4~6mg/L", .18)]]
    text = "\n".join(block.text for block in blocks)
    item = candidate(text)

    def sources(req, root, native, images, first_page, cache, deadline):
        cache[1] = blocks
        return [text], {1}, []

    monkeypatch.setattr(pdf_vision, "images_for_pdf", lambda *args, **kwargs: {1: b"synthetic-image"})
    monkeypatch.setattr(engine, "prepared_sources", sources)
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: Extraction(candidates=[item]))
    monkeypatch.setattr(main, "load_settings", lambda: settings)
    with TestClient(main.app) as client:
        response = client.post("/screen", json=req.model_dump(mode="json"))

    assert response.status_code == 200
    result = next(value for value in response.json()["candidates"] if value["quote"] == text)
    assert result["valueText"] == text and result["evidenceType"] == "OCR"
    ranges = {value["metric"]: value for value in result["visualRanges"]}
    assert ranges["BOD"]["period"] == "2024년 1분기 ~ 2025년 2분기" and ranges["BOD"]["status"] == "OCR_MATCHED"
    assert ranges["SS"]["period"] is None and ranges["SS"]["status"] == "REVIEW_REQUIRED"
    assert ranges["SS"]["region"] is None

@pytest.mark.parametrize("source_value,value", [
    ("1000", "1000"), ("10000", "10000"), ("1,000", "1000"),
    ("1000.25", "1000.25"), ("10,000.25", "10000.25"), ("2025", "2025"),
])
def test_screen_http_large_measurement_keeps_shared_period_and_succeeds(pipeline, monkeypatch, source_value, value):
    from fastapi.testclient import TestClient
    from app import main

    period = "2024년 1분기~2024년 2분기"
    first_row, second_row = f"방류수 BOD {source_value} mg/L", "SS 2 mg/L"
    text = f"{period}\n{first_row}\n{second_row}"
    req, settings = pipeline([text])
    item = candidate(text)
    item.period = period
    item.measurements = [Measurement(sourceQuote=row, metric=metric, value=number, unit="mg/L", period=period,
                                     scope=None, kind="ACTUAL", aggregation=None)
                         for row, number, metric in [(first_row, value, "BOD"), (second_row, "2", "SS")]]
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: Extraction(candidates=[item]))
    monkeypatch.setattr(main, "load_settings", lambda: settings)
    with TestClient(main.app) as client:
        response = client.post("/screen", json=req.model_dump(mode="json"))

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "SUCCEEDED" and body["errorCode"] is None and body["warnings"] == []
    assert len(body["units"]) == 1 and body["units"][0]["status"] == "SUCCEEDED"
    assert body["units"][0]["errorCode"] is None
    actual, = body["candidates"]
    assert actual["quote"] == text and actual["period"] == period
    assert [(entry["metric"], entry["value"], entry["period"]) for entry in actual["measurements"]] == [
        ("BOD", value, period), ("SS", "2", period)]


@pytest.mark.parametrize("new_period", ["2025", "2025년", "2025.07.01", "2025-07-01", "2025/07/01",
                                        "3분기", "하반기", "Q3", "7월", "2025\n주간 소음",
                                        "2025\n개선 조치", "2025\n종류별 조사", "2025\n종 다양성"])
def test_screen_http_real_period_change_preserves_source_and_reports_partial(pipeline, monkeypatch, new_period):
    from fastapi.testclient import TestClient
    from app import main

    period = "2024년 1분기~2024년 2분기"
    text = f"{period}\n방류수 BOD 1 mg/L\n{new_period}\nSS 2 mg/L"
    req, settings = pipeline([text])
    item = candidate(text)
    item.period = period
    item.measurements = [Measurement(sourceQuote=row, metric=metric, value=value, unit="mg/L", period=period,
                                     scope=None, kind="ACTUAL", aggregation=None)
                         for row, value, metric in [("BOD 1 mg/L", "1", "BOD"), ("SS 2 mg/L", "2", "SS")]]
    monkeypatch.setattr(engine, "responses_extract", lambda *args, **kwargs: Extraction(candidates=[item]))
    monkeypatch.setattr(main, "load_settings", lambda: settings)
    with TestClient(main.app) as client:
        response = client.post("/screen", json=req.model_dump(mode="json"))

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "PARTIAL" and body["errorCode"] == "UNGROUNDED_MEASUREMENT"
    assert len(body["units"]) == 1 and body["units"][0]["status"] == "FAILED"
    assert body["units"][0]["errorCode"] == "UNGROUNDED_MEASUREMENT"
    actual, = body["candidates"]
    assert actual["quote"] == text and actual["period"] is None
    assert [(entry["metric"], entry["value"], entry["period"]) for entry in actual["measurements"]] == [
        ("BOD", "1", period), ("SS", "2", None)]
