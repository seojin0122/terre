package kr.terre.domain.disclosure.model;

/**
 * 그 채우는 방법(evidence_rule)에 속한 활성 지표의 자동 근거 생성용 정의.
 *
 * @param evidenceClass 근거 분류 — SECURED · OBTAINABLE · CORP_INPUT. 없으면 null
 */
public record IndicatorRuleRow(long id, String code, String name, String evidenceClass, String mvpScope) {
	public IndicatorRuleRow(long id, String evidenceClass) {
		this(id, null, null, evidenceClass, null);
	}
}
