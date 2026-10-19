package kr.terre.domain.organization.model;

/**
 * 기업 플랜.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum OrganizationPlan {

	/** 무료 */
	FREE,

	/** 유료 */
	PRO;
}
