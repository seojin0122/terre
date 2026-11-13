package kr.terre.renewal.admin;

import kr.terre.renewal.admin.dto.AdminOrgRow;
import kr.terre.renewal.admin.dto.AdminUserRow;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 관리자의 계정 · 기업 SQL (member · organization) */
@Repository
public class AdminAccountRepository {

    /** 바꾸기 전후 확인에 쓰는 계정 값 */
    public record UserState(long id, String role, String status) {
    }

    private static final String USER_SELECT = """
            SELECT u.id, u.email, u.name, u.org_id, o.name AS org, u.role, u.status, u.user_type, u.created_at::text AS created_at
            FROM member u LEFT JOIN organization o ON o.id = u.org_id
            """;

    private static final String ORG_SELECT = """
            SELECT o.id, o.name, o.plan, o.contract_status,
                   (SELECT count(*) FROM member u WHERE u.org_id = o.id) AS users,
                   (SELECT count(*) FROM site s WHERE s.org_id = o.id) AS sites,
                   (SELECT count(*) FROM customer_project p WHERE p.org_id = o.id) AS projects
            FROM organization o
            """;

    private final JdbcTemplate db;

    public AdminAccountRepository(JdbcTemplate db) {
        this.db = db;
    }

    /** 계정 목록(최근 가입 순). role · status 가 null 이면 거르지 않는다 */
    public List<AdminUserRow> users(String role, String status) {
        return db.query(USER_SELECT + """
                WHERE (?::text IS NULL OR u.role = ?) AND (?::text IS NULL OR u.status = ?)
                ORDER BY u.created_at DESC, u.id DESC""", (rs, i) -> userRow(rs), role, role, status, status);
    }

    public Optional<AdminUserRow> userRow(long id) {
        return db.query(USER_SELECT + "WHERE u.id = ?", (rs, i) -> userRow(rs), id).stream().findFirst();
    }

    public Optional<UserState> user(long id) {
        return db.query("SELECT id, role, status FROM member WHERE id = ?",
                (rs, i) -> new UserState(rs.getLong("id"), rs.getString("role"), rs.getString("status")), id).stream().findFirst();
    }

    /** 관리자 수 검사와 역할·정지 변경을 한 순서로 처리해 동시 회수로 관리자가 사라지지 않게 한다. */
    public void lockAccountChanges() {
        db.query("SELECT pg_advisory_xact_lock(hashtext('rnw_admin_account_state'))",rs->null);
    }

    /** 사용 중인 관리자 수(마지막 관리자를 잃지 않게) */
    public int activeAdmins() {
        Integer n = db.queryForObject("SELECT count(*) FROM member WHERE role = 'ADMIN' AND status = 'ACTIVE'", Integer.class);
        return n == null ? 0 : n;
    }

    public void updateRole(long id, String role) {
        db.update("UPDATE member SET role = ? WHERE id = ?", role, id);
    }

    public void updateStatus(long id, String status) {
        db.update("UPDATE member SET status = ? WHERE id = ?", status, id);
    }

    /** 기업 목록(이름 순): 계정 · 사업장 · 고객 프로젝트 수 */
    public List<AdminOrgRow> orgs() {
        return db.query(ORG_SELECT + "ORDER BY o.name, o.id", (rs, i) -> orgRow(rs));
    }

    public Optional<AdminOrgRow> org(long id) {
        return db.query(ORG_SELECT + "WHERE o.id = ?", (rs, i) -> orgRow(rs), id).stream().findFirst();
    }

    public void updatePlan(long id, String plan) {
        db.update("UPDATE organization SET plan = ? WHERE id = ?", plan, id);
    }

    public void updateContract(long id, String status) {
        db.update("UPDATE organization SET contract_status = ? WHERE id = ?", status, id);
    }

    private static AdminUserRow userRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new AdminUserRow(rs.getLong("id"), rs.getString("email"), rs.getString("name"), rs.getObject("org_id", Long.class),
                rs.getString("org"), rs.getString("role"), rs.getString("status"), rs.getString("user_type"), rs.getString("created_at"));
    }

    private static AdminOrgRow orgRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new AdminOrgRow(rs.getLong("id"), rs.getString("name"), rs.getString("plan"), rs.getString("contract_status"),
                rs.getLong("users"), rs.getLong("sites"), rs.getLong("projects"));
    }
}
