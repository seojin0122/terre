package kr.terre.renewal.admin.dto;

/**
 * 업로드 현황 한 줄.
 *
 * @param kind      OBSERVATION_CSV(종 관측 기록) · COMPANY_TABLES(대조표) · LAYER_GEOJSON(레이어) · MONITORING_CSV(모니터링) · EVIDENCE_DOC(근거 문서)
 * @param project   고객 프로젝트(고객사 · 대상지). 프로젝트와 상관없는 파일이면 null
 * @param saved     저장했는지. false 면 형식 오류 등으로 저장하지 않은 파일
 */
public record UploadLogRow(long id, String kind, String fileName, long sizeBytes, String uploadedBy, String uploaderRole,
                           Long projectId, String project, boolean saved, Integer rowsSaved, String message, String createdAt) {
}
