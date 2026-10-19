package kr.terre.domain.organization.model;

/**
 * 실행 계약 상태. ACTIVE 인 기업만 고객 프로젝트를 만들 수 있다..
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum ContractStatus {

	/** 계약 없음 */
	NONE,

	/** 계약 중 */
	ACTIVE,

	/** 계약 종료 */
	ENDED;
}
