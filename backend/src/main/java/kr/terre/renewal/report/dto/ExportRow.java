package kr.terre.renewal.report.dto;

/**
 * 내보낸 보고서 목록의 한 줄.
 *
 * @param scopeType     스냅샷의 보고서 범위(ORGANIZATION · SITE). 범위를 저장하기 전 보고서는 null
 * @param scopeSiteName 사업장 보고서면 그 이름
 */
public record ExportRow(long id, String framework, String format, String status, String message, String createdAt,
                        String scopeType, String scopeSiteName) {
}
