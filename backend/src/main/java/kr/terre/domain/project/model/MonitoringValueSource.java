package kr.terre.domain.project.model;

/**
 * 모니터링 측정값을 넣은 방법.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum MonitoringValueSource {

	/** 직접 */
	DIRECT,

	/** CSV 파일 */
	CSV;
}
