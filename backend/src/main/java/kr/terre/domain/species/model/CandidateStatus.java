package kr.terre.domain.species.model;

/**
 * 종 후보 검토 상태.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum CandidateStatus {

	/** 미검토 */
	UNREVIEWED,

	/** 유지 */
	KEEP,

	/** 추가 근거 필요 */
	NEED_MORE,

	/** 제외 */
	EXCLUDED;
}
