package kr.terre.renewal.admin;

import kr.terre.renewal.admin.dto.ReferenceItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** 기준 자료 현황을 읽는다. 쓰기 없음 */
@Repository
public class ReferenceStatusRepository {

    /** 적용 중인 버전 */
    public record ActiveVersion(String label, String dataVersion, String refDate, String appliedAt, String registeredAt) {
    }

    /** 자료 개수와 대표 값 */
    public record Totals(long rows, String version, String refDate, String appliedAt, String registeredAt) {
        public Totals(long rows, String version, String refDate, String appliedAt) {
            this(rows, version, refDate, appliedAt, null);
        }
    }

    private final JdbcTemplate db;

    public ReferenceStatusRepository(JdbcTemplate db) {
        this.db = db;
    }

    public Optional<ActiveVersion> activeTable(String kind) {
        return db.query("""
                SELECT label, data_version, ref_date::text AS ref_date, NULL::text AS activated_at, uploaded_at::text AS uploaded_at
                FROM table_version WHERE kind = ? AND active ORDER BY id DESC LIMIT 1""",
                (rs, i) -> new ActiveVersion(rs.getString("label"), rs.getString("data_version"), rs.getString("ref_date"), rs.getString("activated_at"), rs.getString("uploaded_at")),
                kind).stream().findFirst();
    }

    /** 사업장별 가장 최근 진단이 지금 적용 중인 버전을 썼는지 센다 */
    public ReferenceItem.Usage usage(String kind) {
        return db.queryForObject("""
                WITH latest AS (
                    SELECT DISTINCT ON (site_id) site_id, table_versions->>? AS version_id
                    FROM assessment ORDER BY site_id, id DESC),
                active AS (SELECT max(id)::text AS id FROM table_version WHERE kind = ? AND active)
                SELECT count(*) FILTER (WHERE latest.version_id = active.id) AS current_count,
                       count(*) FILTER (WHERE latest.version_id IS DISTINCT FROM active.id) AS older_count
                FROM latest CROSS JOIN active""",
                (rs, i) -> new ReferenceItem.Usage(rs.getLong("current_count"), rs.getLong("older_count")), kind, kind);
    }

    public long activeRows(String kind) {
        String sql = switch (kind) {
            case "INDUSTRY_PRESSURE" -> "SELECT count(*) FROM industry_pressure WHERE version_id = (SELECT max(id) FROM table_version WHERE kind = 'INDUSTRY_PRESSURE' AND active)";
            case "ISSUE_ACTIVITY" -> "SELECT count(*) FROM issue_activity WHERE version_id = (SELECT max(id) FROM table_version WHERE kind = 'ISSUE_ACTIVITY' AND active)";
            default -> "SELECT count(*) FROM indicator WHERE active";
        };
        Long n = db.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }

    /** 적용 중인 산업분류 대응표 */
    public Optional<Totals> industryMapping() {
        return db.query("SELECT row_count, label, NULL::text AS activated_at, uploaded_at::text AS uploaded_at FROM (SELECT (metadata->>'row_count')::bigint AS row_count,label,uploaded_at,active,id FROM table_version WHERE kind='INDUSTRY_MAPPING') mapping WHERE active ORDER BY id DESC LIMIT 1",
                (rs, i) -> new Totals(rs.getLong("row_count"), rs.getString("label"), null, rs.getString("activated_at"), rs.getString("uploaded_at"))).stream().findFirst();
    }

    /** 공식 보호종 목록. 지금 효력이 있는 목록 한 벌만 있다 */
    public Totals endangeredList() {
        return db.queryForObject("SELECT count(*) AS n, max(source) AS version FROM species WHERE endangered_grade IS NOT NULL",
                (rs, i) -> new Totals(rs.getLong("n"), rs.getString("version"), null, null));
    }

    /** 보호지역. 기준일은 종류마다 달라 가장 최근 값을 보여 준다 */
    public Totals protectedAreas() {
        return db.queryForObject("""
                SELECT (SELECT count(*) FROM protected_area) AS n,
                       (SELECT count(*) FROM protected_kind) AS kinds,
                       (SELECT max(ref_date)::text FROM protected_kind) AS ref_date""",
                (rs, i) -> new Totals(rs.getLong("n"), rs.getLong("kinds") + "종", rs.getString("ref_date"), null));
    }

    /** 컨설턴트가 올린 종 관측 기록 */
    public Totals observations() {
        return db.queryForObject("SELECT count(*) AS n, max(created_at)::text AS last_at FROM species_observation",
                (rs, i) -> new Totals(rs.getLong("n"), null, null, rs.getString("last_at")));
    }

    public Totals frameworks() {
        return db.queryForObject("""
                SELECT (SELECT count(*) FROM indicator WHERE active) AS n, (SELECT count(*) FROM framework) AS kinds""",
                (rs, i) -> new Totals(rs.getLong("n"), rs.getLong("kinds") + "종", null, null));
    }

    public long settings() {
        Long n = db.queryForObject("SELECT count(*) FROM app_setting", Long.class);
        return n == null ? 0 : n;
    }

    /** 데이터 출처 표(바닥글 출처 안내)의 기준 시점 */
    public Optional<String> sourceAsOf(String code) {
        // as_of 가 비어 있는 출처(배경지도 등)도 있다. 값이 없으면 빈 값으로 돌려준다
        return db.query("SELECT as_of FROM data_source WHERE code = ?", (rs, i) -> rs.getString(1), code).stream()
                .filter(java.util.Objects::nonNull).findFirst();
    }
}
