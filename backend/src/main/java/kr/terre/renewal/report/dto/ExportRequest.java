package kr.terre.renewal.report.dto;

/**
 * 보고서 내보내기 요청.
 *
 * @param format   PDF 또는 XLSX
 * @param siteId      첨부 지도에 찍힌 사업장. 보고서 범위를 정하지 않는다
 * @param mapImage    화면 지도를 찍은 이미지 (data:image/... 주소, PDF 에만 쓴다)
 * @param scopeSiteId 보고서 범위의 사업장. 없으면 기업 전체
 */
public record ExportRequest(String framework, String format, Long siteId, String mapImage, Long scopeSiteId) {
}
