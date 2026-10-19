package kr.terre.domain.member.model;

/**
 * 회원 계정 상태.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum MemberStatus {

	/** 승인 대기 */
	PENDING,

	/** 사용 중 */
	ACTIVE,

	/** 정지 */
	DISABLED;
}
