package kr.terre.renewal.report.dto;

/**
 * 보고서 파일 만들기 진행 상태.
 *
 * @param status  QUEUED · RUNNING · DONE · FAILED
 * @param message 실패했을 때 사용자에게 보여 줄 문장
 */
public record ExportStatus(long id, String status, String format, String message) {
}
