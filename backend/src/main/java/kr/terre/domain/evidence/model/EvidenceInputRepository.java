package kr.terre.domain.evidence.model;

import java.util.Optional;

/**
 * 기업 입력 근거(evidence, 출처 키 manual)와 못 채운 이유(indicator_explanation) 저장소 포트. 구현은 infrastructure 가 맡는다.
 * 둘 다 (기업, 지표, 사업장) 마다 한 줄이다. 사업장이 null 이면 기업 공통이다.
 */
public interface EvidenceInputRepository {

	/** 지금 기업 입력 근거에 붙어 있는 첨부 파일 번호. 근거나 파일이 없으면 빈 Optional 이다. */
	Optional<Long> currentUploadId(long orgId, Long siteId, long indicatorId);

	/**
	 * 기업 입력 근거를 넣거나 바꾼다(한 줄). 새 파일을 주지 않으면 전에 붙인 파일을 그대로 두고, removeFile 이면 뗀다.
	 * 신뢰도는 새 줄을 넣을 때만 검증 전(PREDICTED)으로 정하고, 이미 있는 줄을 고칠 때는 그대로 둔다.
	 */
	void upsertManual(long orgId, Long siteId, long indicatorId, CorpEvidence evidence, String sourceLabel);

	/** 승인할 때 다른 사람이 이미 입력한 근거는 보존한다. */
	boolean insertManualIfAbsent(long orgId, long siteId, long indicatorId, CorpEvidence evidence, String sourceLabel);

	/** 저장된 기업 입력 근거. 없으면 빈 Optional 이다. */
	Optional<ManualEvidence> findManual(long orgId, Long siteId, long indicatorId);

	/** 못 채운 이유를 넣거나 바꾼다(한 줄). */
	void upsertExplanation(long orgId, Long siteId, long indicatorId, Explanation explanation, long updatedBy);

	/** 저장된 못 채운 이유. 없으면 빈 Optional 이다. */
	Optional<SavedExplanation> findExplanation(long orgId, Long siteId, long indicatorId);
}
