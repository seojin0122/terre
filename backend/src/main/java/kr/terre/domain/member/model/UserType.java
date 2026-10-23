package kr.terre.domain.member.model;

/**
 * 사용자 유형. 첫 설정에서 고르는 담당 업무이다.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 * 화면에 보이는 문구는 프론트가 가지고 있고, 서버는 코드값만 안다.
 */
public enum UserType {

	/** ESG 담당 */
	ESG,

	/** 환경 · 안전 */
	ENV,

	/** 경영기획 · 재무 */
	PLANNING,

	/** 기타 */
	OTHER;
}
