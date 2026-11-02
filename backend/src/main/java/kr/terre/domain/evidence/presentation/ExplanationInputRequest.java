package kr.terre.domain.evidence.presentation;

import jakarta.validation.constraints.Size;

/**
 * PUT /report/items/{id}/explanation 요청 본문. frontend/src/lib/api.ts 의 ExplanationInput 과 같다.
 * 고른 종류의 칸만 채운다(해당 없음: 사유 / 측정 불가: 사유 · 개선 계획 / 추정값: 추정값 · 산출 방법 · 가정).
 *
 * @param kind NOT_MATERIAL 해당 없음 · NOT_MEASURABLE 측정 불가 · ESTIMATE 추정값
 */
public record ExplanationInputRequest(
		String kind,
		@Size(max = 2000, message = "사유는 2000자 이하로 적어 주세요.") String reason,
		@Size(max = 2000, message = "개선 계획은 2000자 이하로 적어 주세요.") String plan,
		@Size(max = 200, message = "추정값은 200자 이하로 적어 주세요.") String estimateValue,
		@Size(max = 2000, message = "산출 방법은 2000자 이하로 적어 주세요.") String method,
		@Size(max = 2000, message = "가정은 2000자 이하로 적어 주세요.") String assumption) {
}
