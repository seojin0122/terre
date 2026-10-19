package kr.terre.domain.species.model;

/**
 * 종 후보 출처 종류.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum CandidateSourceKind {

	/** 문서 */
	DOCUMENT,

	/** 공공 기록 */
	PUBLIC_RECORD,

	/** 직접 입력 */
	MANUAL;
}
