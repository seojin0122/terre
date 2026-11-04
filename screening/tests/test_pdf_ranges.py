from decimal import Decimal

import pytest

from app.pdf_models import Candidate, VisualEvidence
from app.pdf_ocr import TextBlock
from app.pdf_ranges import enrich_ranges, proposed_ranges


def candidate(text):
    return Candidate(indicatorId=1, page=3, quote="", valueText="table", statementKind="UNCLEAR",
                     period=None, scope=None, measurements=[], evidenceType="IMAGE",
                     visualEvidence=[VisualEvidence(page=3, observation="table", transcribedText=text)])


def block(text, top, left=0.20, confidence=0.95):
    return TextBlock(text=text, region=(left, top, left + 0.25, top + 0.012), confidence=confidence)


def test_only_matching_ranges_in_the_effluent_table_receive_a_region():
    item = candidate(
        "오수처리시설 방류수질\n공사시 3단계(2018년 1분기 ~ 2028년 2분기)\n"
        "2024년 1분기 ~ 2025년 2분기\nBOD: 1.20 ~ 4.50 mg/L\nSS: 2 ~ 6 mg/L\n"
        "총대장균군: 20 ~ 30개/100㎖\n지하수질\nT-P: 3 ~ 9 mg/L"
    )
    blocks = [block("오수처리시설 방류수질", 0.10),
              block("공사시 3단계(2018년 1분기 ~ 2028년 2분기)", 0.12),
              block("2024년 1분기 ~ 2025년 2분기", 0.14),
              block("o BOD: 1.20 ~ 4.50 ㎎/L", 0.16),
              block("SS: 2 ~ 7 mg/L", 0.18),
              block("SS: 2 ~ 6 mg/L", 0.18, left=0.55),
              block("대장균군: 20 ~ 30개/100mL", 0.20),
              block("지하수질", 0.22),
              block("SS: 2 ~ 6 mg/L", 0.24)]
    ranges = {r.metric: r for r in enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges}
    assert set(ranges) == {"BOD", "SS", "대장균군"}
    assert ranges["BOD"].lowerBound == Decimal("1.20")
    assert ranges["BOD"].upperBound == Decimal("4.50")
    assert ranges["BOD"].period == "2024년 1분기 ~ 2025년 2분기"
    assert ranges["BOD"].page == 3 and ranges["BOD"].region == blocks[3].region
    assert ranges["대장균군"].status == "OCR_MATCHED"
    assert ranges["SS"].status == "REVIEW_REQUIRED" and ranges["SS"].region is None


def test_unknown_period_or_ocr_failure_keeps_review_required():
    item = candidate("방류수질 / 공사시 3단계(2018년 1분기 ~ 2028년 2분기) / BOD: 1 ~ 3 mg/L")
    ranges = enrich_ranges(item, [], proposed_ranges(item)).visualRanges
    assert len(ranges) == 1
    assert ranges[0].period is None and ranges[0].status == "REVIEW_REQUIRED"


def test_ambiguous_ocr_locations_are_not_verified():
    item = candidate("방류수질 / 2024년 1분기 ~ 2025년 2분기 / T-N: 1 ~ 3 mg/L")
    blocks = [block("방류수질", 0.10), block("2024년 1분기 ~ 2025년 2분기", 0.12),
              block("T-N: 1 ~ 3 mg/L", 0.14), block("T-N: 1 ~ 3 mg/L", 0.16)]
    assert enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges[0].status == "REVIEW_REQUIRED"


def text_candidate(text):
    return Candidate(indicatorId=99, page=2, quote=text, valueText=text, statementKind="DOCUMENTED",
                     period=None, scope=None, measurements=[], evidenceType="TEXT", visualEvidence=[])


def test_prose_particles_are_parsed_from_grounded_quote_and_image_text():
    text = ("오수처리시설 방류수질 조사결과 2024년 1분기~2025년 2분기 "
            "BOD는 1.20~4.50mg/L, SS는 2~6mg/L, T-N은 3~8mg/L, T-P는 0.1~0.3mg/L이다.")
    source = text_candidate(text)
    ranges = proposed_ranges(source)
    assert [r.metric for r in ranges] == ["BOD", "SS", "T-N", "T-P"]
    assert all(r.period == "2024년 1분기 ~ 2025년 2분기" for r in ranges)
    assert ranges == proposed_ranges(candidate(text))


def test_air_noise_and_soil_ranges_keep_their_units():
    for text, metric, unit, medium in [
        ("대기질 2024년 1분기~2025년 2분기 PM₁₀:7~72㎍/m³", "PM10", "µg/m³", "air"),
        ("대기질 2024년 1분기~2025년 2분기 NO₂는 0.01~0.03ppm", "NO2", "ppm", "air"),
        ("2025년 상반기~하반기 소음 야간:50~61dB(A)", "야간 소음", "dB(A)", "noise"),
        ("토양 2024년 1분기~2025년 2분기 TPH(mg/kg):10~20", "TPH", "mg/kg", "soil"),
    ]:
        ranges = proposed_ranges(candidate(text))
        assert len(ranges) == 1
        assert (ranges[0].metric, ranges[0].unit, ranges[0].medium) == (metric, unit, medium)
        assert ranges[0].period


def test_unit_in_adjacent_table_cell_is_linked_only_with_its_metric_row():
    item = candidate("방류수질 / 2024년 1분기~2025년 2분기 / BOD:1~3mg/L")
    blocks = [block("방류수질", .10), block("2024년 1분기~2025년 2분기", .12),
              TextBlock(text="BOD", region=(.20,.14,.25,.152), confidence=.95),
              TextBlock(text="1~3", region=(.27,.14,.35,.152), confidence=.95),
              TextBlock(text="mg/L", region=(.37,.14,.43,.152), confidence=.95),
              block("SS:1~3mg/L", .14, left=.55)]
    ranges = enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges
    assert len(ranges) == 1 and ranges[0].status == "OCR_MATCHED"
    assert ranges[0].region == (.20,.14,.43,.152)


def test_wrapped_prose_range_keeps_original_page_coordinates():
    item = candidate("방류수질 / 2024년 1분기~2025년 2분기 / BOD는 1~3mg/L")
    blocks = [block("방류수질", .10), block("2024년 1분기~2025년 2분기", .12),
              block("BOD는 1~", .14), block("3mg/L", .16)]
    result = enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges[0]
    assert result.status == "OCR_MATCHED" and result.region == pytest.approx((.20,.14,.45,.172))


def test_same_values_in_another_medium_or_period_are_not_used():
    item = candidate("방류수질 / 2024년 1분기~2025년 2분기 / BOD는 1~3mg/L")
    blocks = [block("방류수질",.10), block("2023년 1분기~2023년 2분기",.12), block("BOD는 1~3mg/L",.14),
              block("지하수질",.16), block("2024년 1분기~2025년 2분기",.18), block("BOD는 1~3mg/L",.20)]
    assert enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges[0].status == "REVIEW_REQUIRED"


def test_low_confidence_unit_and_standard_ranges_remain_unconfirmed():
    item = candidate("방류수질 / 2024년 1분기~2025년 2분기 / BOD는 1~3mg/L")
    blocks = [block("방류수질",.10),block("2024년 1분기~2025년 2분기",.12),
              block("BOD는 1~3mg/L",.14,confidence=.79)]
    assert enrich_ranges(item,blocks,proposed_ranges(item)).visualRanges[0].status == "REVIEW_REQUIRED"
    assert proposed_ranges(candidate("방류수질 허용기준 BOD:1~3mg/L")) == []
    halfyear = candidate("소음 공사기간 2024년 상반기~2025년 하반기 야간:40~50dB(A)")
    assert proposed_ranges(halfyear)[0].period is None


def test_conflicting_units_reversed_values_and_unrelated_count_are_not_ranges():
    for value in ("BOD:1mg/L~3mg/kg", "SS:9~2mg/L", "이식수목 1000~1100주"):
        assert proposed_ranges(candidate("방류수질 2024년 1분기~2025년 2분기 " + value)) == []


def test_ocr_zero_in_bod_label_only_changes_the_derived_metric():
    item = candidate("방류수질 / 2024년 1분기~2025년 2분기 / BOD는 1~3mg/L")
    text = "B0D는 1~3mg/L"
    blocks = [block("방류수질",.10),block("2024년 1분기~2025년 2분기",.12),block(text,.14)]
    result = enrich_ranges(item,blocks,proposed_ranges(item)).visualRanges[0]
    assert result.metric == "BOD" and result.status == "OCR_MATCHED"
    assert blocks[-1].text == text
    assert proposed_ranges(candidate("방류수질 B8D는 1~3mg/L")) == []


def test_suspected_coliform_unit_is_never_guessed_from_the_model():
    item = candidate("방류수질 / 2024년 1분기~2025년 2분기 / 대장균군:20~30개/100mL")
    blocks = [block("방류수질",.10),block("2024년 1분기~2025년 2분기",.12),block("대장균군:20~30개/100m4",.14)]
    result = enrich_ranges(item,blocks,proposed_ranges(item)).visualRanges[0]
    assert result.status == "REVIEW_REQUIRED" and result.region is None


def indicator(identifier, name, requirements):
    from app.pdf_models import Indicator
    return Indicator(id=identifier,framework="test",code=f"TEST-{identifier}",name=name,
                     requirements=requirements,inputType="number",siteScoped=False)


def source_request(indicators):
    from app.pdf_models import ScreenRequest
    return ScreenRequest(filePath="synthetic.pdf",fileName="synthetic.pdf",indicators=indicators)


def test_source_verified_ranges_complete_missing_water_candidates_without_a_model_guess():
    from app.pdf_ranges import source_range_candidates
    blocks = [block("오수처리시설 방류수질",.10),block("2024년 1분기~2025년 2분기",.12),
              block("BOD:1~3mg/L",.14),block("SS:2~4mg/L",.16)]
    text = "\n".join(b.text for b in blocks)
    request = source_request([indicator(1,"폐수 배출량·오염물질 농도","폐수량(m³), 오염물질 농도"),
                              indicator(2,"운영 데이터 기반 영향 지표","지표·측정치와 방법"),
                              indicator(3,"대기오염물질 배출량","대기오염물질 배출량(톤)")])
    result = source_range_candidates(request,[text],3,{3},{3:blocks})
    assert [c.indicatorId for c in result] == [1,2]
    assert all(c.page==3 and c.evidenceType=="OCR" and not c.measurements and not c.visualEvidence for c in result)
    assert all(c.quote==text and c.valueText==text and c.statementKind=="UNCLEAR" for c in result)


def test_source_range_linking_rejects_air_concentration_as_tonne_emissions():
    from app.pdf_ranges import source_range_candidates
    blocks = [block("대기질",.10),block("2024년 1분기~2025년 2분기",.12),block("PM10:10~20µg/m³",.14)]
    text = "\n".join(b.text for b in blocks)
    request = source_request([indicator(1,"대기오염물질 배출량","대기오염물질 배출량(톤)"),
                              indicator(2,"운영 데이터 기반 영향 지표","지표·측정치와 방법"),
                              indicator(3,"폐수 배출량·오염물질 농도","농도")])
    result = source_range_candidates(request,[text],2,{2},{2:blocks})
    assert [c.indicatorId for c in result] == [2]


def test_source_range_fallback_requires_unique_exact_ocr_source_and_context():
    from app.pdf_ranges import source_range_candidates
    blocks = [block("방류수질",.10),block("2024년 1분기~2025년 2분기",.12),block("BOD:1~3mg/L",.14)]
    text = "\n".join(b.text for b in blocks)
    request = source_request([indicator(1,"폐수 농도","폐수 농도")])
    assert source_range_candidates(request,[text],2,set(),{2:blocks}) == []
    assert source_range_candidates(request,[text+"\n"+text],2,{2},{2:blocks}) == []
    duplicated = blocks + [TextBlock(text=b.text,region=(b.region[0],b.region[1]+.3,b.region[2],b.region[3]+.3),confidence=.95) for b in blocks]
    assert source_range_candidates(request,["\n".join(b.text for b in duplicated)],2,{2},{2:duplicated}) == []
    mixed = blocks[:2]+[block("지하수질",.13)]+blocks[2:]
    assert source_range_candidates(request,["\n".join(b.text for b in mixed)],2,{2},{2:mixed}) == []


def test_unsupported_new_date_never_inherits_the_previous_quarter():
    from app.pdf_ranges import source_range_candidates
    blocks = [block("방류수질",.10),block("2024년 1분기~2024년 2분기",.12),
              block("BOD:1~3mg/L",.14),block("2025년 1월~2025년 2월",.16),block("SS:2~4mg/L",.18)]
    text = "\n".join(b.text for b in blocks)
    request = source_request([indicator(1,"폐수 농도","폐수 농도")])
    result = source_range_candidates(request,[text],2,{2},{2:blocks})
    assert len(result) == 1
    assert [r.metric for r in enrich_ranges(result[0],blocks,proposed_ranges(result[0])).visualRanges] == ["BOD"]
    item = candidate(text)
    ranges = {value.metric: value for value in enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges}
    assert ranges["BOD"].status == "OCR_MATCHED"
    assert ranges["SS"].period is None and ranges["SS"].status == "REVIEW_REQUIRED"


@pytest.mark.parametrize("title", ["유입수질", "먹는물수질", "우수수질", "해수수질"])
def test_other_water_medium_stops_the_effluent_section(title):
    from app.pdf_ranges import source_range_candidates
    blocks = [block("방류수질",.10),block("2024년 1분기~2024년 2분기",.12),
              block("BOD:1~3mg/L",.14),block(title,.16),block("SS:2~4mg/L",.18)]
    text = "\n".join(b.text for b in blocks)
    request = source_request([indicator(1,"폐수 농도","폐수 농도")])
    result = source_range_candidates(request,[text],2,{2},{2:blocks})
    assert len(result) == 1
    assert [r.metric for r in enrich_ranges(result[0],blocks,proposed_ranges(result[0])).visualRanges] == ["BOD"]


def test_standard_heading_and_suffix_are_not_measured_ranges():
    from app.pdf_ranges import source_range_candidates
    for rows in ([block("BOD:1~3mg/L (허용기준)",.14)],
                 [block("허용기준",.14),block("BOD:1~3mg/L",.16)]):
        blocks = [block("방류수질",.10),block("2024년 1분기~2024년 2분기",.12),*rows]
        text = "\n".join(b.text for b in blocks)
        request = source_request([indicator(1,"폐수 농도","폐수 농도")])
        assert source_range_candidates(request,[text],2,{2},{2:blocks}) == []
        assert proposed_ranges(candidate(text)) == []


@pytest.mark.parametrize("row,expected", [
    ("BOD(mg/L):1~2,000", ("1", "2000")),
    ("BOD(mg/L):1,000~2,000.50", ("1000", "2000.50")),
    ("BOD\nmg/L\n1~3", ("1", "3")),
    ("BOD(mg/L):1~2×10³", None),
    ("BOD(mg/L):1~2/3", None),
    ("BOD(mg/L):1~2,00", None),
    ("BOD(mg/L):1~2%", None),
])
def test_range_numbers_are_complete_tokens_without_truncating_unsupported_expressions(row, expected):
    text = "방류수질\n2024년 1분기~2024년 2분기\n" + row
    blocks = [block("방류수질", .10), block("2024년 1분기~2024년 2분기", .12), block(row, .14)]
    ranges = enrich_ranges(candidate(text), blocks, proposed_ranges(candidate(text))).visualRanges
    if expected is None:
        assert ranges == []
    else:
        assert len(ranges) == 1
        assert (ranges[0].lowerBound, ranges[0].upperBound) == tuple(map(Decimal, expected))
        assert ranges[0].status == "OCR_MATCHED"


@pytest.mark.parametrize("label", ["기준", "법정기준", "관리기준", "목표", "목표값"])
def test_explicit_standard_and_target_rows_are_not_verified_measurements(label):
    from app.pdf_ranges import source_range_candidates
    for rows in ([block(f"BOD:1~3mg/L ({label})", .14)],
                 [block(label, .14), block("BOD:1~3mg/L", .16)]):
        blocks = [block("방류수질", .10), block("2024년 1분기~2024년 2분기", .12), *rows]
        text = "\n".join(b.text for b in blocks)
        request = source_request([indicator(1, "폐수 농도", "폐수 농도")])
        assert source_range_candidates(request, [text], 2, {2}, {2: blocks}) == []
        assert proposed_ranges(candidate(text)) == []


def test_native_text_ranges_remain_review_only_without_requesting_ocr(monkeypatch, tmp_path):
    from time import monotonic
    from app.pdf_ranges import enrich_candidates
    from app import pdf_ocr

    def forbidden_ocr(*args, **kwargs):
        raise AssertionError("native text must not invoke OCR")

    monkeypatch.setattr(pdf_ocr, "extract_pdf_region", forbidden_ocr)
    text = "방류수질 2024년 1분기~2025년 2분기 BOD는 1~3mg/L"
    item = text_candidate(text)
    request = source_request([indicator(99,"폐수 농도","폐수 농도")])
    cache = {2:[block("방류수질",.10),block("2024년 1분기~2025년 2분기",.12),block("BOD는 1~3mg/L",.14)]}
    result = list(enrich_candidates([item],request,tmp_path,cache,monotonic()+60))
    assert len(result) == 1 and result[0].evidenceType == "TEXT" and result[0].quote == text
    assert len(result[0].visualRanges) == 1
    assert result[0].visualRanges[0].status == "REVIEW_REQUIRED"
    assert result[0].visualRanges[0].region is None


@pytest.mark.parametrize("a_confidence,selected", [(.50, "A"), (.99, "A"), (.50, "B")])
def test_ocr_ranges_only_use_the_quoted_facility(a_confidence, selected):
    blocks = [block("A 사업장 방류수질", .10), block("2024년 1분기~2024년 2분기", .12),
              block("BOD:1~3mg/L", .14, confidence=a_confidence),
              block("B 사업장 방류수질", .50), block("2024년 1분기~2024년 2분기", .52),
              block("BOD:1~3mg/L", .54)]
    section = blocks[:3] if selected == "A" else blocks[3:]
    quote = "\n".join(b.text for b in section)
    item = text_candidate(quote).model_copy(update={"evidenceType": "OCR", "scope": f"{selected} 사업장"})

    result = enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges[0]

    if selected == "A" and a_confidence < .8:
        assert result.status == "REVIEW_REQUIRED" and result.region is None
    else:
        assert result.status == "OCR_MATCHED" and result.region == section[-1].region


def test_missing_or_repeated_ocr_quote_never_confirms_a_range_elsewhere():
    blocks = [block("방류수질", .10), block("2024년 1분기~2024년 2분기", .12),
              block("BOD:1~3mg/L", .14)]
    quote = "\n".join(b.text for b in blocks)
    item = text_candidate(quote).model_copy(update={"evidenceType": "OCR"})
    duplicate = [b.model_copy(update={"region": (b.region[0], b.region[1]+.4, b.region[2], b.region[3]+.4)})
                 for b in blocks]
    for source, original in ((blocks, item.model_copy(update={"quote": "원문에 없는 이름 " + quote})),
                             (blocks + duplicate, item)):
        result = enrich_ranges(original, source, proposed_ranges(original)).visualRanges[0]
        assert result.status == "REVIEW_REQUIRED" and result.region is None

@pytest.mark.parametrize("new_period", ["3분기", "3~4분기", "하반기", "Q3", "Q3-Q4", "7월", "7~9월", "2026년", "2026년 1월~2026년 2월"])
@pytest.mark.parametrize("evidence_type", ["IMAGE", "OCR"])
def test_new_period_boundary_preserves_prior_range_and_keeps_later_range_for_review(new_period, evidence_type):
    previous = "2024년 1분기~2025년 2분기"
    blocks = [block("방류수질", .10), block(previous, .12), block("BOD:1~3mg/L", .14),
              block(new_period, .16), block("SS:4~6mg/L", .18)]
    text = "\n".join(b.text for b in blocks)
    item = candidate(text) if evidence_type == "IMAGE" else text_candidate(text).model_copy(update={"evidenceType": "OCR"})
    result = {value.metric: value for value in enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges}
    assert set(result) == {"BOD", "SS"}
    assert result["BOD"].period == "2024년 1분기 ~ 2025년 2분기"
    assert result["BOD"].status == "OCR_MATCHED" and result["BOD"].region == blocks[2].region
    assert result["SS"].period is None and result["SS"].status == "REVIEW_REQUIRED" and result["SS"].region is None
    assert item.quote == ("" if evidence_type == "IMAGE" else text)


@pytest.mark.parametrize("new_period", ["3분기", "하반기", "Q3", "7월", "2026년"])
def test_automatic_source_ranges_stop_before_unsupported_following_period(new_period):
    from app.pdf_ranges import source_range_candidates
    blocks = [block("방류수질", .10), block("2024년 1분기~2025년 2분기", .12), block("BOD:1~3mg/L", .14),
              block(new_period, .16), block("SS:4~6mg/L", .18)]
    text = "\n".join(b.text for b in blocks)
    request = source_request([indicator(99, "폐수 농도", "폐수 농도")])
    result = source_range_candidates(request, [text], 2, {2}, {2: blocks})
    assert len(result) == 1 and result[0].quote == "\n".join(b.text for b in blocks[:3])
    ranges = enrich_ranges(result[0], blocks, proposed_ranges(result[0])).visualRanges
    assert [value.metric for value in ranges] == ["BOD"] and ranges[0].status == "OCR_MATCHED"


def test_new_supported_period_binds_only_following_ranges_including_automatic_candidates():
    from app.pdf_ranges import source_range_candidates
    first = "2024년 1분기~2024년 2분기"
    second = "2025년 3분기~2025년 4분기"
    blocks = [block("방류수질", .10), block(first, .12), block("BOD:1~3mg/L", .14),
              block(second, .16), block("SS:4~6mg/L", .18)]
    text = "\n".join(b.text for b in blocks)
    item = text_candidate(text).model_copy(update={"evidenceType": "OCR"})
    ranges = {value.metric: value for value in enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges}
    assert ranges["BOD"].period == "2024년 1분기 ~ 2024년 2분기"
    assert ranges["SS"].period == "2025년 3분기 ~ 2025년 4분기"
    assert all(value.status == "OCR_MATCHED" for value in ranges.values())
    request = source_request([indicator(99, "폐수 농도", "폐수 농도")])
    automatic = source_range_candidates(request, [text], 2, {2}, {2: blocks})
    confirmed = {(value.metric, value.period) for source in automatic
                 for value in enrich_ranges(source, blocks, proposed_ranges(source)).visualRanges
                 if value.status == "OCR_MATCHED"}
    assert confirmed == {(value.metric, value.period) for value in ranges.values()}


@pytest.mark.parametrize("new_period", ["3분기", "하반기", "Q3"])
def test_period_heading_in_another_column_does_not_reset_the_selected_column(new_period):
    from app.pdf_ranges import matched_regions
    blocks = [block("방류수질", .10), block("2024년 1분기~2025년 2분기", .12), block("BOD:1~3mg/L", .14),
              block(new_period, .16, left=.65), block("SS:4~6mg/L", .18)]
    selected_text = "\n".join(b.text for b in blocks if b.region[0] < .5)
    ranges = enrich_ranges(candidate(selected_text), blocks, proposed_ranges(candidate(selected_text))).visualRanges
    assert {value.metric for value in ranges if value.status == "OCR_MATCHED"} == {"BOD", "SS"}
    assert {value.metric for value in matched_regions(blocks)} == {"BOD", "SS"}


def test_construction_period_between_range_rows_does_not_replace_observation_period():
    blocks = [block("방류수질", .10), block("2024년 1분기~2025년 2분기", .12), block("BOD:1~3mg/L", .14),
              block("공사기간 2026년 상반기~2027년 하반기", .16), block("SS:4~6mg/L", .18)]
    text = "\n".join(b.text for b in blocks)
    ranges = enrich_ranges(candidate(text), blocks, proposed_ranges(candidate(text))).visualRanges
    assert {value.metric for value in ranges} == {"BOD", "SS"}
    assert all(value.period == "2024년 1분기 ~ 2025년 2분기" and value.status == "OCR_MATCHED" for value in ranges)

@pytest.mark.parametrize("new_period", ["3분기", "하반기", "Q3"])
def test_multiline_ocr_block_preserves_ranges_before_a_new_period(new_period):
    text = ("방류수질\n2024년 1분기~2025년 2분기\nBOD:1~3mg/L\n"
            + new_period + "\nSS:4~6mg/L")
    blocks = [block(text, .10)]
    item = text_candidate(text).model_copy(update={"evidenceType": "OCR"})
    ranges = {value.metric: value for value in enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges}
    assert ranges["BOD"].status == "OCR_MATCHED" and ranges["BOD"].region == blocks[0].region
    assert ranges["SS"].period is None and ranges["SS"].status == "REVIEW_REQUIRED"


def test_explicit_period_after_an_unknown_period_restores_only_subsequent_rows():
    text = ("방류수질\n2024년 1분기~2024년 2분기\nBOD:1~3mg/L\n하반기\nSS:4~6mg/L\n"
            "2025년 3분기~2025년 4분기\nT-N:7~9mg/L")
    blocks = [block(text, .10), block("T-P:0.1~0.3mg/L", .13)]
    item = candidate(text + "\n" + blocks[1].text)
    ranges = {value.metric: value for value in enrich_ranges(item, blocks, proposed_ranges(item)).visualRanges}
    assert ranges["BOD"].period == "2024년 1분기 ~ 2024년 2분기" and ranges["BOD"].status == "OCR_MATCHED"
    assert ranges["SS"].period is None and ranges["SS"].status == "REVIEW_REQUIRED"
    assert all(ranges[metric].period == "2025년 3분기 ~ 2025년 4분기" and ranges[metric].status == "OCR_MATCHED"
               for metric in ("T-N", "T-P"))
