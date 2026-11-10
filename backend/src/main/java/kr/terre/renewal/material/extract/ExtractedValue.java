package kr.terre.renewal.material.extract;

import java.math.BigDecimal;

/**
 * Excel 한 칸에서 읽은 값과 그 위치.
 *
 * @param section 묶음(예: IBAT_SUMMARY, BRF_CATEGORY)
 * @param key     묶음 안에서 항목을 가리키는 이름
 * @param label   화면에 보일 이름. 원본 머리글을 그대로 쓴다
 * @param state   VALUE · NOT_APPLICABLE · NOT_ASSESSED · EMPTY. 해당 없음과 빈 값을 0 으로 합치지 않는다
 * @param text    읽은 글자(원본 표기 그대로)
 * @param num     숫자로 읽을 수 있을 때만
 * @param sheet   시트 이름
 * @param cell    칸 주소(예: B12)
 */
public record ExtractedValue(String section, String key, String label, String state, String text, BigDecimal num, String unit, String sheet, String cell) {
    public static final String VALUE = "VALUE", NOT_APPLICABLE = "NOT_APPLICABLE", NOT_ASSESSED = "NOT_ASSESSED", EMPTY = "EMPTY";
}
