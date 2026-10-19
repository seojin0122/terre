package kr.terre.domain.report.model;

/**
 * 보고서 만들기 상태.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum ReportStatus {

	/** 대기 */
	QUEUED,

	/** 만드는 중 */
	RUNNING,

	/** 완료 */
	DONE,

	/** 실패 */
	FAILED;
}
