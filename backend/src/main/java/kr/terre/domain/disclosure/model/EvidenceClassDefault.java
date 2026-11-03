package kr.terre.domain.disclosure.model;

/** 카탈로그의 근거 분류가 비었을 때 채우는 방법에 맞춰 공개할 기본 분류. */
public final class EvidenceClassDefault {

	private EvidenceClassDefault() {
	}

	public static String of(String rule, String configured) {
		// 명시된 분류는 보존하고, 비어 있는 분류만 채우는 방법별로 보완한다.
		if (configured != null) {
			return configured;
		}
		return switch (rule) {
			case "map", "diag" -> "SECURED";
			case "corp" -> "CORP_INPUT";
			default -> "OBTAINABLE";
		};
	}
}
