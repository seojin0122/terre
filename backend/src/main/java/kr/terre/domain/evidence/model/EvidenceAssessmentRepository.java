package kr.terre.domain.evidence.model;

/**
 * 진단(assessment)이 자동으로 남기는 근거(evidence, 출처 키 assessment) 저장소 포트. 구현은 infrastructure 가 맡는다.
 * (기업, 지표, 사업장) 마다 한 줄이고, 유일 인덱스(org_id, indicator_id, site_id, origin_key='assessment')로 upsert 한다.
 */
public interface EvidenceAssessmentRepository {

	/**
	 * 진단으로 생긴 자동 근거를 넣거나 바꾼다(한 줄). evidenceClass 는 그 지표의 정의값(evidence_class)을 그대로 쓴다.
	 *
	 * @param orgId       근거가 속할 기업 번호
	 * @param siteId      근거가 속할 사업장 번호
	 * @param indicatorId 근거를 남길 지표 번호
	 * @param assessmentId 이 근거를 만든 진단 번호
	 * @param evidenceClass 근거 분류(SECURED/OBTAINABLE/CORP_INPUT)
	 */
	void upsertAssessmentEvidence(long orgId, long siteId, long indicatorId, long assessmentId, String evidenceClass);
}
