package kr.terre.domain.project.model;

/**
 * 업로드 파일 종류.
 * DB 에는 상수 이름 그대로(문자열) 저장하므로, 이름이나 값을 바꾸면 데이터와 맞지 않게 된다.
 */
public enum UploadKind {

	/** 종 관측 CSV */
	OBSERVATION_CSV,

	/** 기업 대조표 */
	COMPANY_TABLES,

	/** 지도 레이어 */
	LAYER_GEOJSON,

	/** 모니터링 CSV */
	MONITORING_CSV,

	/** 근거 문서 */
	EVIDENCE_DOC;
}
