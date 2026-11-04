import pytest

from app.pdf_models import Candidate, Indicator, VisualEvidence
from app.pdf_screen import AnalysisError
from app.pdf_semantics import period_matches, validate_indicator


@pytest.mark.parametrize("preceding", ["BOD 1000 mg/L", "BOD 10000 mg/L", "BOD 1,000 mg/L",
    "BOD 1000.25 mg/L", "BOD 2025 mg/L", "BOD 2025.5 mg/L", "BOD 2025\nmg/L",
    "BOD 2025~2026 mg/L", "설비번호 2025", "설비1000",
    "수목 2025주", "수목 2025주를 이식", "생물 2025종"])
def test_prior_measurements_and_identifiers_do_not_start_a_new_period(preceding):
    period = "2024년 1분기~2024년 2분기"
    prefix = f"{period}\n방류수 {preceding}\nSS "
    assert period_matches(period, prefix + "2 mg/L", before=prefix)


@pytest.mark.parametrize("next_period", ["2025", "2025년", "2025연간", "2025.07.01", "2025-07-01",
    "2025/07/01", "2025-07", "2025/07", "2025~2026", "2025년 1분기", "3분기", "하반기", "Q3", "7월",
    "2025\n주간 소음", "2025\n개선 조치", "2025\n종류별 조사", "2025\n종 다양성",
    "2025\n톤수별 배출량", "2025\n리터 단위 배출량", "2025\n헥타르별 복원면적"])
def test_actual_date_or_period_headers_still_stop_inheritance(next_period):
    period = "2024년 1분기~2024년 2분기"
    prefix = f"{period}\n방류수 BOD 1 mg/L\n{next_period}\nSS "
    assert not period_matches(period, prefix + "2 mg/L", before=prefix)


def test_isolated_year_like_numeric_row_does_not_prove_the_previous_period():
    period = "2024년 1분기~2024년 2분기"
    prefix = f"{period}\n방류수 BOD\n2025\nmg/L\nSS "
    assert not period_matches(period, prefix + "2 mg/L", before=prefix)


def indicator(name, requirements, input_type="number", item_id=731):
    return Indicator(id=item_id, framework="TEST", code="DYNAMIC-CODE", name=name,
                     requirements=requirements, inputType=input_type, siteScoped=False)


def candidate(text, *, image=False, observation="이미지 해석", value_text="검토 후보"):
    return Candidate(indicatorId=731, page=3, quote="" if image else text, valueText=value_text,
                     statementKind="UNCLEAR" if image else "DOCUMENTED", period=None, scope=None, measurements=[],
                     evidenceType="IMAGE" if image else "TEXT",
                     visualEvidence=[VisualEvidence(page=3, observation=observation, transcribedText=text)] if image else [])


@pytest.mark.parametrize("text,definition", [
    ("PM10 농도 7~72 µg/m³, NO2 0.01~0.03 ppm", indicator("대기오염물질 종류별 배출량", "종류별 배출량(톤)")),
    ("정화토양의 TPH 농도 12 mg/kg", indicator("토양 배출 오염물질 종류·양", "토양에 배출한 오염물질 양(톤)")),
    ("수목 1,075주 본이식 완료", indicator("사업장별 복원·재활 면적(ha)", "완료 면적(ha)")),
    ("PM10 농도 12 µg/m³. 표기 단위는 톤이다.", indicator("대기오염물질 종류별 배출량", "배출량(톤)")),
    ("TPH 농도 12 mg/kg. 질량 단위 안내 1톤", indicator("토양 배출 오염물질 종류·양", "오염물질 양(톤)")),
])
@pytest.mark.parametrize("image", [True, False])
def test_incompatible_quantity_dimensions_are_rejected(text, definition, image):
    with pytest.raises(AnalysisError) as error:
        validate_indicator(candidate(text, image=image), definition)
    assert error.value.code == "INDICATOR_QUANTITY_MISMATCH"


@pytest.mark.parametrize("text,definition", [
    ("대기오염물질 연간 배출량은 1.25톤", indicator("대기오염물질 종류별 배출량", "배출량(톤)")),
    ("토양 오염물질 배출량 1,250 kg", indicator("토양 배출 오염물질 종류·양", "종류별 양(톤)")),
    ("복원 면적 0.25 ha", indicator("사업장별 복원·재활 면적(ha)", "완료 면적(ha)")),
    ("방류수 BOD 0.4~7.7 mg/L", indicator("폐수 배출량·오염물질 농도", "폐수 배출량(m³), 농도, 온도")),
    ("폐수 배출량 65,600 m³", indicator("폐수 배출량·오염물질 농도", "폐수 배출량(m³), 농도, 온도")),
    ("배출수 온도 23°C", indicator("폐수 배출량·오염물질 농도", "폐수 배출량(m³), 농도, 온도")),
    ("공사 구간에서 세륜기를 설치하고 매일 살수차를 운영함.", indicator("회피·저감 조치", "적용 조치 설명", "text")),
    ("수목 1,075주를 본이식 완료하였음.", indicator("복원·재활 조치와 목표", "적용 조치 설명", "csv")),
    ("소음 36~54 dB(A), 방음벽 추후 설치 예정", indicator("운영 데이터 기반 영향 지표", "측정치와 맥락", "file")),
])
def test_compatible_measurements_and_qualitative_actions_are_preserved(text, definition):
    validate_indicator(candidate(text, image=True), definition)


def test_observation_and_summary_cannot_supply_missing_mass():
    item = candidate("PM10 8 µg/m³", image=True,
                     observation="오염물질 배출량 5톤이 확인됨", value_text="5톤")
    with pytest.raises(AnalysisError):
        validate_indicator(item, indicator("대기오염물질 종류별 배출량", "배출량(톤)"))


def test_only_contents_titles_are_not_action_evidence():
    text = "목차\n1. 사업 개요 .... 1\n2. 저감 조치 결과 .... 20\n3. 복원 실적 .... 31"
    with pytest.raises(AnalysisError) as error:
        validate_indicator(candidate(text, image=True), indicator("회피·저감 조치", "적용 조치 설명", "text"))
    assert error.value.code == "UNGROUNDED_CANDIDATE"


def test_source_fact_on_a_page_with_contents_is_preserved():
    text = "목차\n저감 조치 .... 20\n현장 사진 설명: 세륜기 4개를 설치하였음."
    validate_indicator(candidate(text, image=True), indicator("회피·저감 조치", "적용 조치 설명", "text"))


def test_indicator_ids_do_not_control_quantity_rules():
    with pytest.raises(AnalysisError):
        validate_indicator(candidate("PM10 12 µg/m³", image=True),
                           indicator("대기오염물질 종류별 배출량", "배출량(톤)", item_id=987654))


def test_pollutant_labels_with_digits_and_attached_values_are_preserved():
    definition = indicator("대기오염물질 종류별 배출량", "배출량(톤)")
    validate_indicator(candidate("PM10 배출량1.2t", image=True), definition)
    validate_indicator(candidate("PM10 1.2 t", image=True), definition)


def test_prior_concentration_label_does_not_validate_an_unrelated_mass():
    definition = indicator("토양 배출 오염물질 종류·양", "종류별 양(톤)")
    with pytest.raises(AnalysisError):
        validate_indicator(candidate("TPH 농도 12 mg/kg; 정화토양 처리 3톤", image=True), definition)


def test_named_mass_requirement_cannot_be_replaced_by_an_incidental_concentration_word():
    definition = indicator("대기오염물질 종류별 배출량", "농도 자료와 별도로 종류별 배출량(톤)")
    with pytest.raises(AnalysisError):
        validate_indicator(candidate("PM10 농도 12 µg/m³", image=True), definition)


def test_waste_mass_is_preserved_without_becoming_a_pollutant_emission_mass():
    source = candidate("건설폐기물 위탁처리량 40톤", image=True)
    validate_indicator(source, indicator("폐기물 발생·처리량", "처리 방식별 양(톤)"))
    with pytest.raises(AnalysisError):
        validate_indicator(source, indicator("토양 배출 오염물질 종류·양", "토양에 배출한 오염물질 양(톤)"))


@pytest.mark.parametrize("text,definition", [
    ("토양 TPH 농도는 12 mg/kg. 대기오염물질 연간 배출량은 3톤.",
     indicator("토양 배출 오염물질 종류·양", "토양에 배출한 오염물질 종류별 양(톤)")),
    ("대기 PM10 농도는 12 µg/m³. 토양 오염물질 배출량은 3톤.",
     indicator("대기오염물질 종류별 배출량", "대기오염물질 종류별 배출량(톤)")),
    ("지하수 BOD 농도 2 mg/L", indicator("폐수 배출량·오염물질 농도", "폐수량(m³), 농도와 온도")),
    ("TPH 12 kg", indicator("토양 배출 오염물질 종류·양", "토양에 배출한 오염물질 종류별 양(톤)")),
])
def test_matching_dimension_from_another_or_unknown_medium_cannot_validate_the_indicator(text, definition):
    with pytest.raises(AnalysisError) as error:
        validate_indicator(candidate(text, image=True), definition)
    assert error.value.code == "INDICATOR_QUANTITY_MISMATCH"


@pytest.mark.parametrize("text,definition", [
    ("토양 조사 결과\nTPH 배출량 12 kg",
     indicator("토양 배출 오염물질 종류·양", "토양에 배출한 오염물질 종류별 양(톤)")),
    ("대기 조사 결과\nPM10 3톤",
     indicator("대기오염물질 종류별 배출량", "대기오염물질 종류별 배출량(톤)")),
    ("대기 PM10 농도는 12 µg/m³. 토양 TPH 배출량은 3톤.",
     indicator("토양 배출 오염물질 종류·양", "토양에 배출한 오염물질 종류별 양(톤)")),
])
def test_quantity_keeps_its_own_explicit_medium_when_other_media_are_also_mentioned(text, definition):
    validate_indicator(candidate(text, image=True), definition)


def test_explicit_wastewater_medium_is_not_replaced_by_a_shared_pollutant_name():
    validate_indicator(candidate("방류수 암모니아 농도 2 mg/L", image=True),
                       indicator("폐수 배출량·오염물질 농도", "폐수 배출량(m³), 농도와 온도"))


@pytest.mark.parametrize("row", ["BOD(mg/L):1~3", "BOD\nmg/L\n1~3", "BOD\n1~3\nmg/L"])
def test_unit_before_the_range_or_in_an_adjacent_cell_preserves_water_evidence(row):
    validate_indicator(candidate("방류수질\n2024년 1분기~2024년 2분기\n" + row),
                       indicator("폐수 배출량·오염물질 농도", "폐수 배출량(m³), 농도와 온도"))


def test_range_parser_reuse_does_not_admit_an_air_range_as_emission_mass():
    with pytest.raises(AnalysisError, match="INDICATOR_QUANTITY_MISMATCH"):
        validate_indicator(candidate("대기질 PM10(µg/m³):1~30"),
                           indicator("대기오염물질 종류별 배출량", "배출량(톤)"))
