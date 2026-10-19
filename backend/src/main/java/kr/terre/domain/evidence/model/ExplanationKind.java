package kr.terre.domain.evidence.model;

/**
 * 지표를 못 채운 이유 종류.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum ExplanationKind {

	/** 해당 없음 */
	NOT_MATERIAL,

	/** 측정 불가 */
	NOT_MEASURABLE,

	/** 추정값 */
	ESTIMATE;
}
