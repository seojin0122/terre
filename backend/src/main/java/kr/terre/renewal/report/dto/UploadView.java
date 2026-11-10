package kr.terre.renewal.report.dto;

/**
 * 근거로 첨부한 파일 하나.
 *
 * @param uploadedAt 올린 때
 */
public record UploadView(long id, String fileName, Long sizeBytes, String uploadedAt) {
}
