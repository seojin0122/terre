package kr.terre.domain.evidence.model;

/**
 * 근거 출처 종류.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum EvidenceSourceKind {

	/** 지도 */
	MAP,

	/** 진단 */
	DIAG,

	/** 직접 입력 */
	MANUAL;
}
