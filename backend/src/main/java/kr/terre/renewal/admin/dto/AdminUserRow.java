package kr.terre.renewal.admin.dto;

/**
 * 계정 목록 한 줄(기능명세 32행).
 *
 * @param role   CORP(기업 담당자) · CONSULTANT(컨설턴트) · ADMIN(시스템 관리자)
 * @param status ACTIVE(사용 중) · DISABLED(정지)
 */
public record AdminUserRow(long id, String email, String name, Long orgId, String org, String role, String status,
                           String userType, String createdAt) {
}
