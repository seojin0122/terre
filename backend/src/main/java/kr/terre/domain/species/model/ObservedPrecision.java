package kr.terre.domain.species.model;

/**
 * 관측일 정밀도.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum ObservedPrecision {

	/** 일 */
	DAY,

	/** 월 */
	MONTH,

	/** 연 */
	YEAR;
}
