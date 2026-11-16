"""OCR highlights must point at matched text, not the neighbouring chart or an inferred paragraph."""
from app.renewal_docai import analyze, verify
from copy import deepcopy


def block(text, left, top, right, bottom):
    return {"text": text, "region": [left, top, right, bottom], "confidence": 0.98}


def test_number_highlights_exclude_other_column_and_unmatched_middle_lines():
    blocks = [
        block("위원회는 2022년 환경 전략을 승인했습니다", 0.10, 0.20, 0.45, 0.22),
        block("재생에너지 비중 35.4 %", 0.60, 0.20, 0.92, 0.22),
        block("중간 줄의 다른 활동과 설명", 0.10, 0.23, 0.45, 0.25),
        block("위원회는 2023년부터 매년 성과를 검토합니다", 0.10, 0.26, 0.45, 0.28),
        block("재활용 비중 96.2 %", 0.60, 0.26, 0.92, 0.28),
    ]
    result = verify.numbers_in_order("위원회는 2022년 전략을 승인했고 2023년부터 매년 성과를 검토합니다", blocks)
    assert result["ok"] and result["count"] == 2
    assert len(result["regions"]) == 2
    assert all(r[2] <= 0.45 and r[2] - r[0] < 0.12 for r in result["regions"])
    assert not any(r[1] == 0.23 for r in result["regions"])


def test_number_locations_use_quote_context_instead_of_nearby_chart_years():
    blocks = [
        block("환경 전략은 2022년 승인됐습니다", 0.10, 0.20, 0.45, 0.22),
        block("2022 2023", 0.60, 0.20, 0.92, 0.22),
        block("성과는 2023년부터 매년 검토합니다", 0.10, 0.24, 0.45, 0.26),
    ]
    result = verify.numbers_in_order("환경 전략은 2022년 승인됐습니다 성과는 2023년부터 매년 검토합니다", blocks)
    assert result["ok"]
    assert len(result["regions"]) == 2
    assert all(r[2] <= 0.45 for r in result["regions"])


def test_numbers_without_supported_text_context_do_not_highlight_a_chart():
    blocks = [block("2022 2023", 0.60, 0.20, 0.92, 0.22)]
    result = verify.numbers_in_order("이사회는 2022년에 승인하고 2023년에 활동을 검토했습니다", blocks)
    assert result["ok"] and result["count"] == 2
    assert result["regions"] == []


def test_exact_quote_region_is_clipped_inside_the_matching_block():
    blocks = [block("소개 앞부분 주요 활동을 관리합니다 이후 설명", 0.10, 0.20, 0.45, 0.22),
              block("비율 단위 %", 0.60, 0.20, 0.92, 0.22)]
    result = verify.check_ocr({"ordinal": 0, "quote": "주요 활동을 관리합니다"}, blocks)
    assert result["checkState"] == "OCR_MATCHED"
    assert len(result["regions"]) == 1
    region, = result["regions"]
    assert 0.10 < region[0] < region[2] < 0.45


def test_exact_quote_across_lines_keeps_separate_line_regions():
    blocks = [block("앞부분 주요 활동을", 0.10, 0.20, 0.45, 0.22),
              block("관리하고 성과를 검토합니다 뒷부분", 0.10, 0.24, 0.45, 0.26)]
    regions = verify.regions_for_quote("주요 활동을 관리하고 성과를 검토합니다", blocks)
    assert len(regions) == 2
    assert regions[0][0] > 0.10 and regions[1][2] < 0.45
    assert regions[0][3] < regions[1][1]


def test_mismatched_quote_never_paints_a_fuzzy_paragraph_rectangle():
    blocks = [block("주요 환경 활동을 관리하고 성과를 검토합니다", 0.10, 0.20, 0.45, 0.22),
              block("다른 활동의 비중 35.4 %", 0.60, 0.20, 0.92, 0.22)]
    result = verify.check_ocr({"ordinal": 0, "quote": "주요 환경 활동을 감독하고 성과를 검토합니다"}, blocks)
    assert result["checkState"] == "OCR_MISMATCH"
    assert result["regions"] == []
    assert result["reviewNotes"]


def test_grounded_candidate_highlights_only_its_exact_text_segment():
    quote = "지역별 환경 전담조직이 환경경영 계획을 실행합니다"
    blocks = [block("소개 " + quote + " 기타 설명", 0.10, 0.20, 0.45, 0.22),
              block("오른쪽 그래프 비중 %", 0.60, 0.20, 0.92, 0.22)]
    definitions = [{"id": 7, "framework": "TNFD", "code": "TNFD-RIMB-1", "name": "내부 관리 절차",
                    "requirements": "", "inputType": "text"}]
    candidate = {"ordinal": 0, "indicatorId": 7, "quote": quote, "statementKind": "DOCUMENTED",
                 "measurements": [], "reviewNotes": []}
    result, = analyze.ocr_check(1, [candidate], blocks, definitions, "TNFD")
    assert result["checkState"] == "OCR_MATCHED"
    assert len(result["regions"]) == 1
    assert 0.10 < result["regions"][0][0] < result["regions"][0][2] < 0.45


def test_historical_numeric_display_does_not_upgrade_or_mutate_evidence():
    blocks = [block("환경 전략은 2022년 승인됐습니다", 0.10, 0.20, 0.45, 0.22),
              block("성과는 2023년부터 검토합니다", 0.10, 0.24, 0.45, 0.26)]
    candidate = {"ordinal": 7, "source": "IMAGE", "checkState": "OCR_NUMBERS", "approvedAt": "2026-01-01",
                 "quote": "환경 전략은 2022년 승인됐습니다 성과는 2023년부터 검토합니다",
                 "regions": [[0.1, 0.2, 0.9, 0.6]], "measurements": [{"value": "2022"}]}
    original = deepcopy(candidate)
    result, = verify.display_regions([candidate], blocks)
    assert candidate == original
    assert set(result) == {"ordinal", "regions"} and result["ordinal"] == 7
    assert len(result["regions"]) == 2
    # Display locates the quoted sentences, while the stored numeric-only
    # verification status/approval remain exactly as they were.
    assert all(abs(r[0] - .10) < 1e-9 and abs(r[2] - .45) < 1e-9 for r in result["regions"])


def test_historical_mismatch_can_show_its_location_without_upgrading_verification():
    blocks = [block("정확하게 같은 원문 문장", 0.1, 0.2, 0.4, 0.22)]
    candidate = {"ordinal": 8, "source": "IMAGE", "checkState": "OCR_MISMATCH", "quote": "정확하게 같은 원문 문장"}
    assert verify.display_regions([candidate], blocks) == [{"ordinal": 8, "regions": [[.1, .2, .4, .22]]}]
    assert candidate["checkState"] == "OCR_MISMATCH"


def test_historical_display_handles_missing_or_damaged_positions():
    candidate = {"ordinal": 8, "source": "IMAGE", "checkState": "OCR_NUMBERS", "quote": "2022년부터 2023년까지"}
    assert verify.display_regions([candidate], []) == [{"ordinal": 8, "regions": []}]
    assert verify.display_regions([candidate], [{"text": "2022 2023", "region": None}]) == [{"ordinal": 8, "regions": []}]


def test_display_route_does_not_run_analysis_or_rejudge_history(monkeypatch):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient
    from app.renewal_docai.routes import router

    def forbidden(*args):
        raise AssertionError("표시 좌표 계산에서 분석·재판정 호출 금지")

    monkeypatch.setattr(analyze, "ocr_check", forbidden)
    app = FastAPI()
    app.include_router(router)
    payload = {"page": 1, "displayOnly": True,
               "candidates": [{"ordinal": 8, "source": "IMAGE", "checkState": "OCR_MISMATCH", "quote": "기존 인용"}],
               "blocks": [block("기존 인용", 0.1, 0.2, 0.4, 0.22)]}
    response = TestClient(app).post("/renewal-doc/ocr-check", json=payload)
    assert response.status_code == 200
    assert response.json() == {"results": [{"ordinal": 8, "regions": [[.1, .2, .4, .22]]}]}


def test_existing_check_route_still_uses_verification_by_default(monkeypatch):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient
    from app.renewal_docai.routes import router

    calls = []

    def checked(*args):
        calls.append(args)
        return [{"ordinal": 8, "checkState": "OCR_MATCHED", "regions": []}]

    monkeypatch.setattr(analyze, "ocr_check", checked)
    app = FastAPI()
    app.include_router(router)
    response = TestClient(app).post("/renewal-doc/ocr-check", json={"page": 1, "candidates": [], "blocks": []})
    assert response.status_code == 200
    assert len(calls) == 1
    assert response.json()["results"][0]["checkState"] == "OCR_MATCHED"
