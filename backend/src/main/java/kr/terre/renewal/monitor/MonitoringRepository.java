package kr.terre.renewal.monitor;

import kr.terre.renewal.monitor.dto.KpiRequest;
import kr.terre.renewal.monitor.dto.MonitoringView;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 모니터링 SQL: monitoring_kpi · monitoring_value, 모니터링으로 채우는 근거(evidence, origin_key = monitoring:{KPI 번호}) */
@Repository("renewalMonitorMonitoringRepository")
public class MonitoringRepository {

    /** 프로젝트와 고객사 */
    public record ProjectRef(long id, long orgId, String orgName, String regionName, String startMonth, String contractStatus) {
    }

    /** 저장된 KPI(측정값 없이) */
    public record KpiRow(long id, long projectId, String name, String unit, String activityCode, String activityName, BigDecimal baseline,
                         String baselineMonth, BigDecimal target, String targetMonth, List<String> indicatorCodes, String note) {
    }

    private final JdbcTemplate db;

    public MonitoringRepository(JdbcTemplate db) {
        this.db = db;
    }

    public Optional<ProjectRef> project(long projectId) {
        return db.query("""
                SELECT p.id, p.org_id, o.name AS org_name, r.full_name AS region_name, p.start_month, o.contract_status
                FROM customer_project p JOIN organization o ON o.id = p.org_id LEFT JOIN admin_region r ON r.code = p.region_code
                WHERE p.id = ?""",
                (rs, i) -> new ProjectRef(rs.getLong("id"), rs.getLong("org_id"), rs.getString("org_name"), rs.getString("region_name"),
                        rs.getString("start_month"), rs.getString("contract_status")), projectId).stream().findFirst();
    }

    public List<KpiRow> kpis(long projectId) {
        return db.query(KPI_SELECT + "WHERE k.project_id = ? ORDER BY k.id", (rs, i) -> kpiRow(rs), projectId);
    }

    public Optional<KpiRow> kpi(long kpiId) {
        return db.query(KPI_SELECT + "WHERE k.id = ?", (rs, i) -> kpiRow(rs), kpiId).stream().findFirst();
    }

    private static final String KPI_SELECT = """
            SELECT k.id, k.project_id, k.name, k.unit, k.activity_code, a.name AS activity_name, k.baseline, k.baseline_month,
                   k.target, k.target_month, k.indicator_codes, k.note
            FROM monitoring_kpi k LEFT JOIN activity_type a ON a.code = k.activity_code
            """;

    private static KpiRow kpiRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        Array codes = rs.getArray("indicator_codes");
        List<String> list = codes == null ? List.of() : Arrays.asList((String[]) codes.getArray());
        return new KpiRow(rs.getLong("id"), rs.getLong("project_id"), rs.getString("name"), rs.getString("unit"),
                rs.getString("activity_code"), rs.getString("activity_name"), rs.getBigDecimal("baseline"), rs.getString("baseline_month"),
                rs.getBigDecimal("target"), rs.getString("target_month"), list, rs.getString("note"));
    }

    /** KPI 번호 → 측정값(연월 순). from · to 가 있으면 그 기간만 */
    public Map<Long, List<MonitoringView.Value>> values(long projectId, String from, String to) {
        Map<Long, List<MonitoringView.Value>> out = new LinkedHashMap<>();
        db.query("""
                SELECT v.kpi_id, v.month, v.value, v.source, v.note
                FROM monitoring_value v JOIN monitoring_kpi k ON k.id = v.kpi_id
                WHERE k.project_id = ? AND (?::text IS NULL OR v.month >= ?) AND (?::text IS NULL OR v.month <= ?)
                ORDER BY v.kpi_id, v.month""", rs -> {
            out.computeIfAbsent(rs.getLong("kpi_id"), k -> new ArrayList<>())
                    .add(new MonitoringView.Value(rs.getString("month"), rs.getBigDecimal("value"), rs.getString("source"), rs.getString("note")));
        }, projectId, from, from, to, to);
        return out;
    }

    /** 이 KPI 의 가장 최근 측정값(없으면 비어 있음) */
    public Optional<MonitoringView.Value> latest(long kpiId) {
        return db.query("SELECT month, value, source, note FROM monitoring_value WHERE kpi_id = ? ORDER BY month DESC LIMIT 1",
                (rs, i) -> new MonitoringView.Value(rs.getString("month"), rs.getBigDecimal("value"), rs.getString("source"), rs.getString("note")),
                kpiId).stream().findFirst();
    }

    public long insertKpi(long projectId, KpiRequest r, List<String> codes, long userId) {
        return db.queryForObject("""
                INSERT INTO monitoring_kpi (project_id, activity_code, name, unit, baseline, baseline_month, target, target_month,
                                            indicator_codes, note, created_by)
                VALUES (?, nullif(?, ''), ?, ?, ?, ?, ?, nullif(?, ''), ?::varchar[], nullif(?, ''), ?) RETURNING id""", Long.class,
                projectId, r.activityCode(), r.name().trim(), r.unit().trim(), r.baseline(), r.baselineMonth(), r.target(), r.targetMonth(),
                pgArray(codes), r.note(), userId);
    }

    public void updateKpi(long id, KpiRequest r, List<String> codes) {
        db.update("""
                UPDATE monitoring_kpi SET activity_code = nullif(?, ''), name = ?, unit = ?, baseline = ?, baseline_month = ?, target = ?,
                       target_month = nullif(?, ''), indicator_codes = ?::varchar[], note = nullif(?, '')
                WHERE id = ?""",
                r.activityCode(), r.name().trim(), r.unit().trim(), r.baseline(), r.baselineMonth(), r.target(), r.targetMonth(),
                pgArray(codes), r.note(), id);
    }

    public boolean nameTaken(long projectId, String name, Long exceptId) {
        Integer n = db.queryForObject("SELECT count(*) FROM monitoring_kpi WHERE project_id = ? AND name = ? AND id <> coalesce(?, 0)",
                Integer.class, projectId, name.trim(), exceptId);
        return n != null && n > 0;
    }

    public void deleteKpi(long id) {
        db.update("DELETE FROM monitoring_value WHERE kpi_id = ?", id);
        db.update("DELETE FROM monitoring_kpi WHERE id = ?", id);
    }

    public void upsertValue(long kpiId, String month, BigDecimal value, String source, String note, long userId) {
        db.update("""
                INSERT INTO monitoring_value (kpi_id, month, value, source, note, created_by) VALUES (?, ?, ?, ?, nullif(?, ''), ?)
                ON CONFLICT (kpi_id, month) DO UPDATE SET value = EXCLUDED.value, source = EXCLUDED.source, note = EXCLUDED.note,
                  created_by = EXCLUDED.created_by, updated_at = now()""", kpiId, month, value, source, note, userId);
    }

    public int deleteValue(long kpiId, String month) {
        return db.update("DELETE FROM monitoring_value WHERE kpi_id = ? AND month = ?", kpiId, month);
    }

    /** 이 프로젝트의 KPI 이름 → 번호(CSV 항목 맞추기) */
    public Map<String, Long> kpiIdsByName(long projectId) {
        Map<String, Long> out = new LinkedHashMap<>();
        db.query("SELECT id, name FROM monitoring_kpi WHERE project_id = ?", rs -> {
            out.put(rs.getString("name"), rs.getLong("id"));
        }, projectId);
        return out;
    }

    /** 모니터링으로 채우는 근거항목(지금 쓰는 공시 지표 대조표에서 evidence_rule = monitor) */
    public List<MonitoringView.IndicatorOption> monitorIndicators() {
        return db.query("""
                SELECT code, framework_code, name FROM indicator WHERE active AND evidence_rule = 'monitor' ORDER BY framework_code, sort, code""",
                (rs, i) -> new MonitoringView.IndicatorOption(rs.getString("code"), rs.getString("framework_code"), rs.getString("name")));
    }

    /** 활동(대조표 06, 지금 쓰는 이슈-활동 버전에 있는 것) */
    public List<MonitoringView.ActivityOption> activities() {
        return db.query("""
                SELECT DISTINCT a.code, a.name, a.group_name FROM activity_type a
                JOIN issue_activity ia ON ia.activity_code = a.code
                WHERE ia.version_id = (SELECT max(id) FROM table_version WHERE kind = 'ISSUE_ACTIVITY' AND active)
                ORDER BY a.code""",
                (rs, i) -> new MonitoringView.ActivityOption(rs.getString("code"), rs.getString("name"), rs.getString("group_name")));
    }

    public boolean activityExists(String code) {
        Integer n = db.queryForObject("SELECT count(*) FROM activity_type WHERE code = ?", Integer.class, code);
        return n != null && n > 0;
    }

    /** 근거 다시 쓰기: 이 KPI 의 모니터링 근거를 지우고, 측정값이 있으면 고른 근거항목마다 한 줄씩 넣는다 */
    public void replaceEvidence(long orgId, long kpiId, List<String> codes, String text, String label) {
        String key = "monitoring:" + kpiId;
        db.update("DELETE FROM evidence WHERE org_id = ? AND origin_key = ?", orgId, key);
        if (text == null || codes.isEmpty()) {
            return;
        }
        db.update("""
                INSERT INTO evidence (org_id, site_id, indicator_id, value_text, source_kind, source_label, confidence, verification, class,
                                      origin_key, updated_at)
                SELECT ?, NULL, i.id, ?, 'MONITOR', ?, 'MEDIUM', 'PREDICTED', 'OBTAINABLE', ?, now()
                FROM indicator i WHERE i.active AND i.evidence_rule = 'monitor' AND i.code = ANY(?::varchar[])""",
                orgId, text, label, key, pgArray(codes));
    }

    public void deleteEvidence(long orgId, long kpiId) {
        db.update("DELETE FROM evidence WHERE org_id = ? AND origin_key = ?", orgId, "monitoring:" + kpiId);
    }

    /** ["a","b"] → "{a,b}" (코드는 글자 · 숫자 · 기호만이라 따옴표로 감싼다) */
    static String pgArray(List<String> values) {
        return "{" + String.join(",", values.stream().map(v -> "\"" + v.replace("\\", "").replace("\"", "") + "\"").toList()) + "}";
    }
}
