"""스캔 표 쪽 글자 인식 대조: 기호 · 단위 오인식은 넘기고, 숫자가 빠지면 그 숫자를 알려 준다"""
from app.renewal_docai import analyze, verify


def blk(text, y):
    return {"text": text, "region": [0.1, y, 0.9, y + 0.02]}


PAGE = [blk("ㅇPM-10:7~ 72μg/m(환경기준24hr100μg/m²만족)", 0.10),
        blk("ㅇNO2:0.01~0.03ppm(환경기준24hr0.06ppm 만족)", 0.13),
        blk("ㅇBOD: 0.5 ~9.1mg/L(환경기준 | a(1.Omg/L 이해)~V(10.Omg/L 미맨)등급)", 0.16),
        blk("oT-P: 0.011~0.248mg/L(환경기준Ib~VI등급(0.02이하~0.15초과)", 0.19)]


def test_ocr_numbers_fixes_o_for_zero_and_ignores_unit_subscripts():
    assert verify.ocr_numbers("1.Omg/L ~ 10.Omg/L") == ["1.0", "10.0"]
    assert verify.ocr_numbers("72㎍/㎥ NO₂ 1,234 m³") == ["72", "1234"]


def test_numbers_in_order_passes_with_symbol_misreads_and_gives_number_boxes():
    q = "○ PM-10: 7 ~ 72㎍/㎥(환경기준 24hr 100㎍/㎥ 만족) ○ NO₂: 0.01~0.03ppm(환경기준 24hr 0.06ppm 만족)"
    r = verify.numbers_in_order(q, PAGE)
    assert r["ok"] and r["count"] == 9 and len(r["regions"]) == 9
    assert all(region[2] - region[0] < 0.2 for region in r["regions"])


def test_numbers_in_order_names_the_number_ai_changed():
    q = "○ T-P : 0.011~0.248mg/L (환경기준 Ib~Ⅴ등급(0.020이하~0.15초과)"
    r = verify.numbers_in_order(q, PAGE)
    assert not r["ok"] and r["missing"] == ["0.020"]


def test_ocr_check_sets_numbers_state_and_specific_missing_note():
    defs = [{"id": 7, "framework": "TNFD", "code": "TNFD-MTB-3", "name": "운영 데이터", "requirements": "", "inputType": "file"}]
    cands = [{"ordinal": 0, "indicatorId": 7, "statementKind": "DOCUMENTED", "measurements": [], "reviewNotes": [],
              "quote": "○ BOD : 0.5 ~ 9.1㎎/L (환경기준 Ⅰa(1.0㎎/L 이하)~Ⅴ(10.0㎎/L 미만)등급)"},
             {"ordinal": 1, "indicatorId": 7, "statementKind": "DOCUMENTED", "measurements": [], "reviewNotes": [],
              "quote": "○ T-P : 0.011~0.248mg/L (환경기준 Ib~Ⅴ등급(0.020이하~0.15초과)"}]
    out = {r["ordinal"]: r for r in analyze.ocr_check(2, cands, PAGE, defs, "TNFD")}
    assert out[0]["checkState"] == "OCR_NUMBERS" and out[0]["regions"]
    assert out[1]["checkState"] == "OCR_MISMATCH"
    assert any("찾지 못한 숫자: 0.020" in n for n in out[1]["reviewNotes"])


PHOTOS = [blk("US1-23 (A-Type) 준설중", 0.10), blk("US1-23 (A-Type) 준설전", 0.10 + 0.001),
          blk("2022년 5월 18일", 0.20), blk("2022 년 5월 18일", 0.20 + 0.001),
          blk("US1-23 (A-Type) 준설후", 0.40), blk("2022년 5월 18일", 0.50)]


def test_pieces_joined_with_slash_may_be_reordered():
    """사진 여러 장을 ' / ' 로 이어 적으면서 AI 가 순서를 바꿔도(전 / 중 / 후) 조각마다 맞으면 숫자 대조로 본다"""
    q = "위치 US1-23 (A-Type) 내용 준설 전 일시 2022년 5월 18일 / 위치 US1-23 (A-Type) 내용 준설 중 일시 2022년 5월 18일 / " \
        "위치 US1-23 (A-Type) 내용 준설 후 일시 2022년 5월 18일"
    assert verify.numbers_in_order(q, PHOTOS)["ok"]


def test_single_number_mismatch_does_not_show_misaligned_pairs():
    defs = [{"id": 7, "framework": "TNFD", "code": "TNFD-MTB-3", "name": "운영 데이터", "requirements": "", "inputType": "file"}]
    page = [blk("분석항목 TPH 오염농도(mg/kg) 불검출", 0.1), blk("정화기준(mg/kg) 500 결과 적합", 0.2), blk("시료 14개", 0.3)]
    cands = [{"ordinal": 0, "indicatorId": 7, "statementKind": "DOCUMENTED", "measurements": [], "reviewNotes": [],
              "quote": "분석항목 TPH 오염농도(mg/kg) 불검출 정화기준(mg/kg) 500 결과(지역) 우려기준 미만으로 적합"}]
    out = analyze.ocr_check(35, cands, page, defs, "TNFD")[0]
    assert out["checkState"] == "OCR_MISMATCH"
    assert not any("AI / 글자 인식" in n for n in out["reviewNotes"])
    assert any("숫자는 글자 인식과 같지만" in n for n in out["reviewNotes"])


def test_negative_number_is_not_the_same_as_positive():
    """AI 가 -1.2 로 옮겼는데 글자 인식은 1.2 면 숫자 대조로 보지 않는다(검토에서 재현한 경우)"""
    page = [blk("측정값 1.2~3.4 mg/L", 0.1)]
    r = verify.numbers_in_order("측정값 -1.2~3.4 mg/L", page)
    assert not r["ok"] and r["missing"] == ["-1.2"]
    assert verify.numbers_in_order("측정값 -1.2~3.4 mg/L", [blk("측정값 -1.2~3.4 mg/L", 0.1)])["ok"]


def test_bullet_dash_read_by_ocr_is_not_a_sign():
    """글자 인식이 '- 2024년'의 글머리 줄표를 '-2024' 로 붙여 읽어도 같은 숫자로 본다"""
    page = [blk("-2024년 4분기 ~2025년 3분기", 0.1)]
    assert verify.numbers_in_order("- 2024년 4분기 ~ 2025년 3분기", page)["ok"]
    assert verify.ocr_numbers("PM-10: 7 ~ 72, 0.5-9.1, US1-23") == ["10", "7", "72", "0.5", "9.1", "23"]
