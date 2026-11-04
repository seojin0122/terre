package kr.terre.domain.evidence.model;

/**
 * 진단(assessment)이 자동으로 남기는 근거(evidence, 출처 키 assessment) 저장소 포트. 구현은 infrastructure 가 맡는다.
 * (기업, 지표, 사업장) 마다 한 줄이고, 유일 인덱스(org_id, indicator_id, site_id, origin_key='assessment')로 upsert 한다.
 */
public interface EvidenceAssessmentRepository {

	/**
	 * 진단으로 생긴 자동 근거를 넣거나 바꾼다(한 줄). 재진단하면 내용과 출처도 함께 갱신한다.
	 *
	 * @param orgId        근거가 속할 기업 번호
	 * @param siteId       근거가 속할 사업장 번호
	 * @param assessmentId 이 근거를 만든 진단 번호
	 * @param evidence     이 진단으로 생성한 근거의 내용과 출처
	 */
	void upsertAssessmentEvidence(long orgId, long siteId, long assessmentId, GeneratedAssessmentEvidence evidence);

	/** 자료가 없어 더는 만들 수 없는 자동 근거만 제거한다. 기업 직접 입력은 건드리지 않는다. */
	void deleteAssessmentEvidence(long orgId, long siteId, long indicatorId);
}
