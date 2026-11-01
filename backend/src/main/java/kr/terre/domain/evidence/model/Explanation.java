package kr.terre.domain.evidence.model;

/**
 * 근거를 못 채운 이유(설명 완료) 한 건. 종류마다 꼭 적어야 할 칸을 검사한다.
 * 해당 없음은 사유, 측정 불가는 사유 · 개선 계획, 추정값은 추정값 · 산출 방법 · 가정이 꼭 있어야 한다.
 * 추정값은 근거로 충족한 것이 아니므로 검증 전(Potential) 값으로만 남고, 대응률에서는 "설명 완료"로 따로 센다.
 *
 * @param kind          종류
 * @param reason        사유. 추정값이면 "산출 방법: …\n가정: …" (DB 의 reason 은 비울 수 없고, 예전 화면 · 파일에도 같은 설명이 나오게)
 * @param plan          개선 계획. 측정 불가에서 꼭 적는다(다른 종류에서 적었으면 그대로 둔다)
 * @param estimateValue 추정값(단위까지 글로). 추정값일 때만
 * @param method        산출 방법. 추정값일 때만
 * @param assumption    가정. 추정값일 때만
 */
public record Explanation(ExplanationKind kind, String reason, String plan, String estimateValue, String method,
		String assumption) {

	/** 받은 값을 종류에 맞게 검사해 저장할 설명을 만든다. 맞지 않으면 InvalidEvidenceInputException 이다. */
	public static Explanation of(String kind, String reason, String plan, String estimateValue, String method,
			String assumption) {
		// 1) 종류는 세 가지 중 하나여야 한다
		ExplanationKind k = kindOf(kind);
		String reasonText = blankToNull(reason);
		String planText = blankToNull(plan);
		// 2) 측정 불가는 개선 계획이 꼭 있어야 한다
		if (k == ExplanationKind.NOT_MEASURABLE && planText == null) {
			throw new InvalidEvidenceInputException("측정 불가는 개선 계획도 적어 주세요.");
		}
		// 3) 추정값은 추정값 · 산출 방법 · 가정이 각각 있어야 하고, 사유 칸은 산출 방법 · 가정으로 채운다
		if (k == ExplanationKind.ESTIMATE) {
			String estimate = blankToNull(estimateValue);
			String methodText = blankToNull(method);
			String assumptionText = blankToNull(assumption);
			if (estimate == null) {
				throw new InvalidEvidenceInputException("추정값을 적어 주세요.");
			}
			if (methodText == null || assumptionText == null) {
				throw new InvalidEvidenceInputException("추정값의 산출 방법과 가정을 각각 적어 주세요.");
			}
			return new Explanation(k, "산출 방법: " + methodText + "\n가정: " + assumptionText, planText, estimate,
					methodText, assumptionText);
		}
		// 4) 해당 없음 · 측정 불가는 사유가 꼭 있어야 한다(추정값 칸은 남기지 않는다)
		if (reasonText == null) {
			throw new InvalidEvidenceInputException("사유를 적어 주세요.");
		}
		return new Explanation(k, reasonText, planText, null, null, null);
	}

	private static ExplanationKind kindOf(String kind) {
		String value = kind == null ? "" : kind.trim();
		for (ExplanationKind k : ExplanationKind.values()) {
			if (k.name().equals(value)) {
				return k;
			}
		}
		throw new InvalidEvidenceInputException("못 채운 이유의 종류는 해당 없음 · 측정 불가 · 추정값 중에서 골라 주세요.");
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}
}
