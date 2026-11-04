import json

import pytest

from app import pdf_facts, pdf_screen
from app.config import Settings
from app.pdf_models import Indicator, ScreenRequest


def request(ids=(1,)):
    return ScreenRequest(filePath="synthetic.pdf", fileName="synthetic.pdf", indicators=[
        Indicator(id=i, framework="TEST", code=f"ITEM-{i}", name="원문 근거",
                  requirements="출처와 설명", inputType="text", siteScoped=False)
        for i in ids
    ])


def fact(page=1):
    return {"page":page, "quote":f"Source on page {page}.", "valueText":"source fact",
            "statementKind":"DOCUMENTED", "period":None, "scope":None,
            "measurements":[], "evidenceType":"TEXT", "visualEvidence":[]}


def settings(tmp_path, timeout=120):
    return Settings("api", tmp_path, "https://example.test/v1", "test-only", "test-model", timeout)


def mode(payload):
    return payload["text"]["format"]["name"]


def source_pages(payload):
    return json.loads(payload["input"][0]["content"][0]["text"])["pages"]


def test_source_facts_are_shared_and_failure_is_not_retransmitted(tmp_path, monkeypatch):
    calls = []

    def response(payload, cfg):
        calls.append(mode(payload))
        raise pdf_screen.AnalysisError("UPSTREAM_REJECTED")

    monkeypatch.setattr(pdf_screen, "response_json", response)
    cache = {}
    for req in (request((1, 2)), request((3,))):
        with pytest.raises(pdf_screen.AnalysisError) as error:
            pdf_facts.extract_candidates(req, ["one", "two"], settings(tmp_path), {}, 1, cache, ())
        assert error.value.code == "UPSTREAM_REJECTED"
    assert calls == ["pdf_source_facts"]
    assert cache[(1, 2)] == "UPSTREAM_REJECTED"


def test_incomplete_source_splits_twice_and_preserves_pages_images_and_fact_indices(tmp_path, monkeypatch):
    sources, mappings = [], []

    def response(payload, cfg):
        if mode(payload) == "pdf_source_facts":
            pages = source_pages(payload)
            numbers = [page["page"] for page in pages]
            sources.append(numbers)
            content = payload["input"][0]["content"]
            image_count = sum(part["type"] == "input_image" for part in content)
            assert image_count == len(numbers)
            assert [page["source"] for page in pages] == [
                "OCR" if page in (21, 23) else "PDF_TEXT" for page in numbers
            ]
            if len(pages) > 1:
                raise pdf_screen.AnalysisError("INCOMPLETE_ANALYSIS")
            return json.dumps({"facts":[fact(numbers[0])]})
        mapping = json.loads(payload["input"])
        mappings.append(mapping)
        assert [f["factIndex"] for f in mapping["facts"]] == [0, 1, 2, 3]
        assert [f["page"] for f in mapping["facts"]] == [21, 22, 23, 24]
        item_id = mapping["indicators"][0]["id"]
        return json.dumps({"links":[{"factIndex":i,"indicatorId":item_id} for i in range(4)]})

    monkeypatch.setattr(pdf_screen, "response_json", response)
    cache = {}
    images = {page:b"image" for page in range(21, 25)}
    first = pdf_facts.extract_candidates(request(), ["a","b","c","d"], settings(tmp_path),
                                         images, 21, cache, {21,23})
    second = pdf_facts.extract_candidates(request((2,)), ["a","b","c","d"], settings(tmp_path),
                                          images, 21, cache, {21,23})
    assert sources == [[21,22,23,24],[21,22],[21],[22],[23,24],[23],[24]]
    assert len(mappings) == 2
    assert [c.page for c in first.candidates] == [21,22,23,24]
    assert [c.indicatorId for c in second.candidates] == [2,2,2,2]


@pytest.mark.parametrize("code", ["UPSTREAM_REJECTED", "ANALYSIS_TIMEOUT", "ANALYSIS_REFUSED"])
def test_nonrecoverable_source_errors_are_cached_without_split(tmp_path, monkeypatch, code):
    calls = []

    def response(payload, cfg):
        calls.append(mode(payload))
        raise pdf_screen.AnalysisError(code)

    monkeypatch.setattr(pdf_screen, "response_json", response)
    cache = {}
    for _ in range(2):
        with pytest.raises(pdf_screen.AnalysisError) as error:
            pdf_facts.extract_candidates(request(), ["a"]*10, settings(tmp_path), {}, 1, cache, ())
        assert error.value.code == code
    assert calls == ["pdf_source_facts"]
    assert cache[(1, 10)] == code


def test_invalid_json_failure_is_bounded_and_cached_as_code_only(tmp_path, monkeypatch):
    calls = []

    def response(payload, cfg):
        calls.append([p["page"] for p in source_pages(payload)])
        return "private malformed response that is not JSON"

    monkeypatch.setattr(pdf_screen, "response_json", response)
    cache = {}
    for _ in range(2):
        with pytest.raises(pdf_screen.AnalysisError) as error:
            pdf_facts.extract_candidates(request(), ["a"]*10, settings(tmp_path), {}, 1, cache, ())
        assert error.value.code == "INVALID_ANALYZER_OUTPUT"
    assert calls == [[1,2,3,4,5,6,7,8,9,10],[1,2,3,4,5],[1,2]]
    assert cache[(1, 10)] == "INVALID_ANALYZER_OUTPUT"
    assert all(isinstance(value, str) and value == "INVALID_ANALYZER_OUTPUT" for value in cache.values())


def test_source_split_and_mapping_share_the_remaining_time_budget(tmp_path, monkeypatch):
    clock = [0.0]
    calls = []
    monkeypatch.setattr(pdf_facts, "monotonic", lambda: clock[0])

    def response(payload, cfg):
        pages = source_pages(payload)
        calls.append((len(pages), cfg.analysis_timeout))
        if len(pages) == 2:
            clock[0] += 8
            raise pdf_screen.AnalysisError("INCOMPLETE_ANALYSIS")
        clock[0] += 3
        return json.dumps({"facts":[fact(pages[0]["page"])]})

    monkeypatch.setattr(pdf_screen, "response_json", response)
    cache = {}
    with pytest.raises(pdf_screen.AnalysisError) as error:
        pdf_facts.extract_candidates(request(), ["a","b"], settings(tmp_path, timeout=10), {}, 1, cache, ())
    assert error.value.code == "ANALYSIS_TIMEOUT"
    assert calls == [(2, 10), (1, 2)]
    assert cache[(1, 2)] == "ANALYSIS_TIMEOUT"


def test_mapping_receives_only_the_time_remaining_after_fact_extraction(tmp_path, monkeypatch):
    clock = [0.0]
    calls = []
    monkeypatch.setattr(pdf_facts, "monotonic", lambda: clock[0])

    def response(payload, cfg):
        calls.append((mode(payload), cfg.analysis_timeout))
        if mode(payload) == "pdf_source_facts":
            clock[0] += 8
            return json.dumps({"facts":[fact()]})
        return json.dumps({"links":[{"factIndex":0,"indicatorId":1}]})

    monkeypatch.setattr(pdf_screen, "response_json", response)
    result = pdf_facts.extract_candidates(request(), ["a"], settings(tmp_path, timeout=10), {}, 1, {}, ())
    assert len(result.candidates) == 1
    assert calls == [("pdf_source_facts", 10), ("pdf_fact_links", 2)]


def test_mapping_failure_does_not_discard_successful_source_cache(tmp_path, monkeypatch):
    calls = []

    def response(payload, cfg):
        calls.append(mode(payload))
        if mode(payload) == "pdf_source_facts":
            return json.dumps({"facts":[fact()]})
        return json.dumps({"links":[{"factIndex":999,"indicatorId":1}]})

    monkeypatch.setattr(pdf_screen, "response_json", response)
    cache = {}
    for _ in range(2):
        result = pdf_facts.extract_candidates(request(), ["a"], settings(tmp_path), {}, 1, cache, ())
        assert result.errorCode == "UNGROUNDED_CANDIDATE" and result.candidates == []
    assert calls == ["pdf_source_facts", "pdf_fact_links", "pdf_fact_links"]
    assert [item.page for item in cache[(1, 1)].facts] == [1]


@pytest.mark.parametrize("bad_link", [{"factIndex": 999, "indicatorId": 1}, {"factIndex": 0, "indicatorId": 999}])
@pytest.mark.parametrize("bad_first", [False, True])
def test_invalid_link_does_not_discard_valid_links(tmp_path, monkeypatch, bad_link, bad_first):
    def response(payload, cfg):
        if mode(payload) == "pdf_source_facts":
            return json.dumps({"facts": [fact()]})
        links = [{"factIndex": 0, "indicatorId": 1}, bad_link]
        return json.dumps({"links": links[::-1] if bad_first else links})

    monkeypatch.setattr(pdf_screen, "response_json", response)
    result = pdf_facts.extract_candidates(request(), ["Source on page 1."], settings(tmp_path), {}, 1, {}, ())
    assert result.errorCode == "UNGROUNDED_CANDIDATE"
    assert len(result.candidates) == 1
    assert result.candidates[0].indicatorId == 1 and result.candidates[0].quote == "Source on page 1."


def test_empty_source_does_not_run_mapping(tmp_path, monkeypatch):
    calls = []

    def response(payload, cfg):
        calls.append(mode(payload))
        return '{"facts":[]}'

    monkeypatch.setattr(pdf_screen, "response_json", response)
    cache = {}
    for _ in range(2):
        result = pdf_facts.extract_candidates(request(), ["a"], settings(tmp_path), {}, 1, cache, ())
        assert result.candidates == []
    assert calls == ["pdf_source_facts"]


@pytest.mark.parametrize("facts_per_page,expected", [(50, None), (60, "CANDIDATE_LIMIT")])
def test_split_merge_respects_source_fact_limit_and_caches_failure(tmp_path, monkeypatch, facts_per_page, expected):
    source_calls = []
    mapping_calls = []

    def response(payload, cfg):
        if mode(payload) == "pdf_source_facts":
            pages = source_pages(payload)
            source_calls.append([p["page"] for p in pages])
            if len(pages) > 1:
                raise pdf_screen.AnalysisError("INCOMPLETE_ANALYSIS")
            return json.dumps({"facts":[fact(pages[0]["page"])] * facts_per_page})
        mapping_calls.append(mode(payload))
        return '{"links":[]}'

    monkeypatch.setattr(pdf_screen, "response_json", response)
    cache = {}
    for _ in range(2):
        if expected:
            with pytest.raises(pdf_screen.AnalysisError) as error:
                pdf_facts.extract_candidates(request(), ["a","b"], settings(tmp_path), {}, 1, cache, ())
            assert error.value.code == expected
        else:
            result = pdf_facts.extract_candidates(request(), ["a","b"], settings(tmp_path), {}, 1, cache, ())
            assert result.candidates == []
    assert source_calls == [[1,2],[1],[2]]
    if expected:
        assert cache[(1, 2)] == expected and mapping_calls == []
    else:
        assert len(cache[(1, 2)].facts) == 100 and len(mapping_calls) == 2


def test_merge_validation_failure_uses_a_fixed_cached_error(tmp_path, monkeypatch):
    from pydantic import ValidationError

    original_type = pdf_facts.FactExtraction
    calls = []

    class InvalidMerge:
        model_validate_json = original_type.model_validate_json
        model_json_schema = original_type.model_json_schema

        def __new__(cls, *, facts):
            raise ValidationError.from_exception_data("FactExtraction", [
                {"type":"too_long", "loc":("facts",), "input":facts,
                 "ctx":{"field_type":"List","max_length":0,"actual_length":len(facts)}},
            ])

    def response(payload, cfg):
        pages = source_pages(payload)
        calls.append([p["page"] for p in pages])
        if len(pages) > 1:
            raise pdf_screen.AnalysisError("INCOMPLETE_ANALYSIS")
        return json.dumps({"facts":[fact(pages[0]["page"])]})

    monkeypatch.setattr(pdf_facts, "FactExtraction", InvalidMerge)
    monkeypatch.setattr(pdf_screen, "response_json", response)
    cache = {}
    for _ in range(2):
        with pytest.raises(pdf_screen.AnalysisError) as error:
            pdf_facts.extract_candidates(request(), ["a","b"], settings(tmp_path), {}, 1, cache, ())
        assert error.value.code == "INVALID_ANALYZER_OUTPUT"
    assert calls == [[1,2],[1],[2]]
    assert cache[(1, 2)] == "INVALID_ANALYZER_OUTPUT"


def test_file_deadline_allows_split_and_mapping_beyond_one_request_timeout(tmp_path, monkeypatch):
    clock = [0.0]
    calls = []
    monkeypatch.setattr(pdf_facts, "monotonic", lambda: clock[0])

    def response(payload, cfg):
        name = mode(payload)
        calls.append((name, cfg.analysis_timeout))
        if name == "pdf_source_facts":
            pages = source_pages(payload)
            if len(pages) > 1:
                clock[0] += 80
                raise pdf_screen.AnalysisError("INCOMPLETE_ANALYSIS")
            clock[0] += 30
            return json.dumps({"facts":[fact(pages[0]["page"])]})
        clock[0] += 5
        return json.dumps({"links":[{"factIndex":0,"indicatorId":1},{"factIndex":1,"indicatorId":1}]})

    monkeypatch.setattr(pdf_screen, "response_json", response)
    result = pdf_facts.extract_candidates(
        request(), ["a","b"], settings(tmp_path), {}, 1, {}, (), total_deadline=200)

    assert clock[0] == 145
    assert [candidate.page for candidate in result.candidates] == [1, 2]
    assert calls == [
        ("pdf_source_facts", 120), ("pdf_source_facts", 120),
        ("pdf_source_facts", 90), ("pdf_fact_links", 60),
    ]
    assert all(timeout <= 120 for _, timeout in calls)
