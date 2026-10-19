package kr.terre.domain.assessment.model;

/**
 * 진단 공간 결과의 찾은 것 종류.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum SpatialFindingKind {

	/** 보호지역 */
	PROTECTED_AREA,

	/** 보호종 */
	SPECIES;
}
