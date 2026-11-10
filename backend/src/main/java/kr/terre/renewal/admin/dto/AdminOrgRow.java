package kr.terre.renewal.admin.dto;

/**
 * 기업 한 줄.
 *
 * @param plan           FREE(무료) · PRO(유료). 결제 기능이 없어 결제 · 상담 뒤 관리자가 바꾼다
 * @param contractStatus 실행 계약 상태(모니터링 접근용): NONE(없음) · ACTIVE(계약 중) · ENDED(끝남)
 */
public record AdminOrgRow(long id, String name, String plan, String contractStatus, long users, long sites, long projects) {
}
