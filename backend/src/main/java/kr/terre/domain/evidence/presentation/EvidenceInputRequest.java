package kr.terre.domain.evidence.presentation;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * PUT /report/items/{id}/evidence 요청 본문. frontend/src/lib/api.ts 의 EvidenceInput 과 같다.
 *
 * @param valueText 근거 내용(글). 비우면 그 내용을 지운다
 * @param valueNum  숫자 근거항목의 값
 * @param unit      숫자 값의 단위(숫자와 함께만)
 * @param uploadId  POST /uploads 로 받은 첨부 파일 번호. null 이면 붙여 둔 파일을 뗀다
 */
public record EvidenceInputRequest(
		@Size(max = 5000, message = "근거 내용은 5000자 이하로 적어 주세요.") String valueText,
		@Digits(integer = 14, fraction = 4, message = "숫자는 정수 14자리 · 소수 4자리까지 적어 주세요.") BigDecimal valueNum,
		@Size(max = 30, message = "단위는 30자 이하로 적어 주세요.") String unit,
		Long uploadId) {
}
