"""Review locations tolerate small OCR errors without changing evidence state."""
from copy import deepcopy
from time import perf_counter

import pytest

from app.renewal_docai.quote_locator import MAX_CELLS, QuoteLocator
from app.renewal_docai import verify


QUOTE = "이사회 산하 지속가능경영위원회는 환경 관련 전략과 목표를 승인하고 주요 활동을 관리 감독하고 있습니다."


def block(text, x=.10, y=.2, width=.35):
    return {"text": text, "region": [x, y, x + width, y + .015]}


@pytest.mark.parametrize("read", [QUOTE.replace("주요", "주"), QUOTE.replace("주요", "주X요"),
                                  QUOTE.replace("전략", "천략")])
def test_minor_missing_inserted_or_substituted_character_locates_the_sentence(read):
    boxes = QuoteLocator([block("앞부분 " + read + " 뒷부분")]).locate(QUOTE)
    assert len(boxes) == (2 if "X" in read else 1)
    assert all(.1 < b[0] < b[2] < .45 for b in boxes)
    if "X" in read:
        assert boxes[0][2] < boxes[1][0]  # Do not paint the inserted OCR glyph.


def test_hanja_to_korean_difference_can_locate_an_english_korean_sentence():
    quote = "Global EHS실은 新환경경영전략의 이행 과제를 관리하고 성과를 매년 위원회에 보고합니다."
    boxes = QuoteLocator([block(quote.replace("新", "친"))]).locate(quote)
    assert len(boxes) == 1


def test_column_flow_ignores_chart_labels_between_body_lines_and_splits_boxes():
    parts = ["이사회 산하 지속가능경영위원회는 환경 관련 전략과 목표를 승인하고",
             "주요 활동을 관리 감독하고 있습니다. 다음 해 성과를 매년 검토합니다."]
    blocks = [block(parts[0], y=.2), block("차트 비중 35.4 %", x=.6, y=.2, width=.3),
              block(parts[1].replace("주요", "주"), y=.24),
              block("차트 비중 96.2 %", x=.6, y=.24, width=.3)]
    boxes = QuoteLocator(blocks).locate(" ".join(parts))
    assert len(boxes) == 2
    assert all(b[2] <= .45 for b in boxes)
    assert boxes[0][3] < boxes[1][1]


def test_full_page_fuzzy_alignment_never_highlights_inserted_chart_characters():
    parts = ["이사회 산하 지속가능경영위원회는 환경 관련 전략과 목표를 승인하고",
             "주요 활동을 관리 감독하며 다음 해 성과를 매년 위원회에 보고하고 있습니다.",
             "환경 전담조직은 지역 사업장의 개선 활동을 점검하고 관리 계획의 결과를 검토합니다."]
    # Different indentation prevents any single column stream containing the
    # full quotation. The page stream contains a chart glyph between body lines.
    blocks = [block(parts[0], x=.10, y=.20), block("%", x=.75, y=.22, width=.05),
              block(parts[1], x=.18, y=.24), block(parts[2], x=.26, y=.28)]
    boxes = QuoteLocator(blocks).locate(" ".join(parts))
    assert len(boxes) == 3
    assert all(b[2] < .7 for b in boxes)
    assert [b[1] for b in boxes] == [.20, .24, .28]


@pytest.mark.parametrize("noise_length", [1, 2])
@pytest.mark.parametrize("missing_body_glyph", [False, True])
def test_matching_chart_glyphs_cannot_complete_a_body_quote(noise_length, missing_body_glyph):
    quote = "위원회는환경관련전략과목표를승인하고주요활동을관리감독하며해마다환경관련성과를검토하고있습니다"
    split = 24
    first = quote[:split - noise_length] if missing_body_glyph else quote[:split]
    chart = quote[split - noise_length:split]
    blocks = [block(first, x=.1, y=.2), block(chart, x=.6, y=.23, width=.04),
              block(quote[split:], x=.18, y=.26, width=.27)]
    # Either return a sound body location or abstain. Never use a matching chart
    # glyph to replace a body glyph deleted by OCR or by a tied edit alignment.
    boxes = QuoteLocator(blocks).locate(quote)
    assert all(b[2] <= .45 for b in boxes)


def test_invalid_exact_page_match_does_not_block_valid_fuzzy_column_match():
    quote = "위원회는환경관련전략과목표를승인하고주요활동을관리감독하며해마다환경관련성과를검토하고있습니다"
    split = 24
    blocks = [block(quote[:split - 1], x=.1, y=.2),
              block(quote[split - 1], x=.6, y=.23, width=.04),
              block(quote[split:], x=.1, y=.26)]
    boxes = QuoteLocator(blocks).locate(quote)
    assert len(boxes) == 2
    assert all(b[2] <= .45 for b in boxes)


@pytest.mark.parametrize("state", ["OCR_MATCHED", "OCR_NUMBERS", "OCR_MISMATCH"])
@pytest.mark.parametrize("changed", ["전략을 실행했으며 측정값은 82,000 m³이고 위원회가 관련 성과를 검토했습니다.",
                                    "해당 사업장에는 환경 관리 계획이 없습니다. 위원회는 해마다 관련 성과와 결과를 검토합니다."])
def test_location_is_not_approval_even_for_numeric_or_negation_differences(state, changed):
    original_quote = changed.replace("82,000", "83,000").replace("없습니다", "있습니다")
    candidate = {"ordinal": 8, "source": "IMAGE", "checkState": state, "quote": original_quote,
                 "approvedAt": "2026-01-01", "measurements": [{"value": "83000", "unit": "m³"}],
                 "reviewNotes": ["기존 확인 메모"]}
    before = deepcopy(candidate)
    result, = verify.display_regions([candidate], [block(changed)])
    assert candidate == before
    assert set(result) == {"ordinal", "regions"}
    # This is a review location only. Numeric/negation correctness remains for
    # the separate strict verifier; neither state nor quotation is rewritten.
    assert len(result["regions"]) == 1


def test_unrelated_sentence_and_short_fuzzy_match_have_no_location():
    locator = QuoteLocator([block(QUOTE), block("환경 관리 업무", y=.3)])
    assert locator.locate("우리 회사는 해외 공장에서 재활용 설비 투자와 폐수처리 시설 개선을 완료했습니다.") == []
    assert locator.locate("환경 감독 업무") == []
    assert locator.locate("환경 관리 업무")


def test_errors_spread_across_the_old_eight_anchor_positions_still_locate():
    # Different syllables avoid repeated generic anchors and make the location
    # unique. Eight OCR substitutions are below the 5% location edit budget.
    quote = "".join(chr(0xAC00 + i) for i in range(240))
    changed = list(quote)
    for i in range(8):
        changed[round(i * (len(quote) - 8) / 7) + 3] = "X"
    assert QuoteLocator([block("".join(changed))]).locate(quote)


@pytest.mark.parametrize("changed", [False, True])
def test_duplicate_exact_or_equally_close_sentences_are_ambiguous(changed):
    text = QUOTE.replace("주요", "주") if changed else QUOTE
    locator = QuoteLocator([block(text, y=.2), block(text, y=.5)])
    assert locator.locate(QUOTE) == []


def test_unique_exact_match_wins_over_another_approximate_sentence():
    locator = QuoteLocator([block(QUOTE), block(QUOTE.replace("주요", "주"), y=.5)])
    boxes = locator.locate(QUOTE)
    assert len(boxes) == 1 and boxes[0][1] == .2


def test_budget_exhaustion_never_hides_a_duplicate_and_selects_an_earlier_hit(monkeypatch):
    from app.renewal_docai import quote_locator

    monkeypatch.setattr(quote_locator, "MAX_CELLS", 1000)
    locator = QuoteLocator([block(QUOTE.replace("주요", "주"), x=.1),
                            block(QUOTE.replace("주요", "주"), x=.6)])
    assert locator.locate(QUOTE) == []


def test_whitespace_and_nfkc_variants_locate_without_editing_the_input():
    text = "환경 관리 위원회는 ２０２５년 용수 사용량 ８２,０００ ㎥를 확인하고 결과를 검토합니다."
    locator = QuoteLocator([block(text)])
    assert locator.locate("환경관리위원회는2025년용수사용량82,000m³를확인하고결과를검토합니다.")


@pytest.mark.parametrize("region", [None, [0, 0, 0], [0, 0, 0, 1], [0, .3, 1, .2],
                                    [float("nan"), 0, 1, 1], [True, 0, 1, 1], [-.1, 0, 1, 1]])
def test_bad_ocr_boxes_are_not_painted(region):
    assert QuoteLocator([{"text": QUOTE, "region": region}]).locate(QUOTE) == []


def test_oversized_text_and_excessively_fragmented_highlights_fail_closed():
    from app.renewal_docai.quote_locator import MAX_REGIONS, MAX_SOURCE_CHARS

    assert QuoteLocator([block("X" * (MAX_SOURCE_CHARS + 1))]).locate(QUOTE) == []
    quote = "".join(chr(0xAC00 + i) for i in range(MAX_REGIONS + 1))
    pieces = [block(ch, y=.1 + i / 1000) for i, ch in enumerate(quote)]
    assert QuoteLocator(pieces).locate(quote) == []


def test_repeated_queries_reuse_page_work_and_results_are_independent_copies():
    locator = QuoteLocator([block(QUOTE.replace("주요", "주"))])
    first = locator.locate(QUOTE)
    cells = locator.cells
    first[0][0] = 0
    second = locator.locate(QUOTE)
    assert second[0][0] == .1
    assert locator.cells == cells


def test_large_page_many_queries_are_bounded_without_cross_column_union():
    blocks = [block(f"고유항목{i:04d} 환경관리위원회는 사업장 정보를 확인하고 관련 성과를 검토했습니다.",
                    x=.1 if i % 2 else .6, y=(i % 50) / 60, width=.3) for i in range(5000)]
    start = perf_counter()
    locator = QuoteLocator(blocks)
    found = 0
    # Exact queries plus repeated OCR edits exercise both paths on one page.
    for i in range(300):
        quote = f"고유항목{i:04d} 환경관리위원회는 사업장 정보를 확인하고 관련 성과를 검토했습니다."
        if i % 2:
            quote = quote.replace("관련", "관런")
        boxes = locator.locate(quote)
        found += bool(boxes)
        assert all(b[2] - b[0] <= .301 for b in boxes)
    elapsed = perf_counter() - start
    assert locator.cells <= MAX_CELLS + 80
    assert found >= 150  # All 150 unique exact quotations are actually located.
    # A generous regression ceiling; the stricter measured runtime is reported
    # separately, instead of assuming this is the production HTTP timeout.
    assert elapsed < 8
