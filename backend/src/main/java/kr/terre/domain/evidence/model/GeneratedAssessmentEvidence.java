package kr.terre.domain.evidence.model;

/** 한 진단에서 만든 실제 자동 근거의 내용과 출처. 재진단 때 모든 칸을 새 값으로 바꾼다. */
public record GeneratedAssessmentEvidence(long indicatorId, String valueText, String sourceKind, String sourceLabel,
		String confidence, String verification, String evidenceClass) {
}
