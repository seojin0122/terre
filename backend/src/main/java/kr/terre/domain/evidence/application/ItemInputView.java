package kr.terre.domain.evidence.application;

import kr.terre.domain.evidence.model.ManualEvidence;
import kr.terre.domain.evidence.model.SavedExplanation;

/**
 * 근거항목 하나에 저장된 기업 입력 상태(저장 직후 다시 읽은 값).
 * 근거와 못 채운 이유는 함께 남을 수 있다. 충족 · 설명 완료 · 미충족 판정과 자동 근거는 보고서 목록(#59)이 정한다.
 *
 * @param indicatorId 근거항목(지표) 번호
 * @param siteId      사업장별 근거항목이면 그 사업장, 기업 공통이면 null
 * @param evidence    기업 입력 근거. 없으면 null
 * @param explanation 못 채운 이유. 없으면 null
 */
public record ItemInputView(long indicatorId, Long siteId, ManualEvidence evidence, SavedExplanation explanation) {
}
