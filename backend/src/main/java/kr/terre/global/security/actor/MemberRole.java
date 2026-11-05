package kr.terre.global.security.actor;

/**
 * 회원 역할.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum MemberRole {

	/** 기업 담당자 */
	CORP,

	/** 컨설턴트 */
	CONSULTANT,

	/** 관리자 */
	ADMIN;
}
