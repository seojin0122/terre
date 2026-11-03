package kr.terre.domain.disclosure.model;

/**
 * 그 채우는 방법(evidence_rule)에 속한, 지금 쓰는(active) 지표 한 줄의 번호 · 근거 분류.
 * 진단 저장 때 그 채우는 방법(예: diag)의 지표마다 자동 근거를 쓸 때 쓴다.
 *
 * @param evidenceClass 근거 분류 — SECURED · OBTAINABLE · CORP_INPUT. 없으면 null
 */
public record IndicatorRuleRow(long id, String evidenceClass) {
}
