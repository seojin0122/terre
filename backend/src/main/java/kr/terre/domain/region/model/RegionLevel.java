package kr.terre.domain.region.model;

/**
 * 행정구역 단계.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum RegionLevel {

	/** 시도 */
	SIDO,

	/** 시군구 */
	SGG,

	/** 읍면동 */
	EMD;
}
