package kr.terre.renewal.review.dto;

/** 근거 상태 바꾼 이력 한 줄 */
public record ReviewLogRow(String fromStatus, String toStatus, String comment, String reviewedBy, String reviewedAt) {
}
