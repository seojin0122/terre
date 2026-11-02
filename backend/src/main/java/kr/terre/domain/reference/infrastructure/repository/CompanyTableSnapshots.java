package kr.terre.domain.reference.infrastructure.repository;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import kr.terre.domain.reference.model.CompanyTable;
import kr.terre.domain.reference.model.CompanyTableKind;
import kr.terre.domain.reference.model.CompanyTableVersion;
import kr.terre.domain.reference.model.CompanyWorkbookFingerprint;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** 버전별 값은 기존 표에 두고, 덮어쓰는 명칭·규칙만 기존 metadata에 함께 보존한다. */
final class CompanyTableSnapshots {
    private static final String POLICY = "47-1";
    private static final String PRIORITY_KEYS = "'priority.first_min','priority.check_min',"
            + "'priority.no_location.first_min','priority.no_location.check_min'";
    private record Table(String name, String columns, String keys, String filter, boolean replace) {
        Set<String> columnSet() { return Set.of(columns.split(",")); }
    }
    // 표·열·조건은 이 고정 목록에서만 SQL로 사용한다. 요청이나 저장된 JSON으로 SQL 이름을 만들지 않는다.
    private static final List<Table> PRESSURE = List.of(
            new Table("pressure_type", "code,name,driver,sort,scheme,encore_name", "code", "true", false),
            new Table("pressure_level", "code,name,label,score,sort", "code", "true", false),
            new Table("location_level", "code,name,score,rule,sort", "code", "true", false),
            new Table("priority_matrix", "pressure_level,location_level,group_code", "pressure_level,location_level", "true", true),
            new Table("energy_source", "code,name,encore_activity,sort", "code", "true", false),
            new Table("industry", "code,name,parent_code,source,scheme,encore_rows,energy_mode,energy_source,agg_note", "code", "scheme='KSIC11'", false),
            new Table("app_setting", "key,value,note", "key", "key IN (" + PRIORITY_KEYS + ")", true));
    private static final List<Table> ACTIVITY = List.of(
            new Table("issue_type", "code,name,pressure_codes,spatial_trigger,input_codes,short_name,scheme,location_note,sort", "code", "true", false),
            new Table("activity_type", "code,name,group_code,group_name,scale,size_ha,duration_months,standards,scheme,mitigation_step,ecosystem,description,difficulty,expected_effect,exec_available,basis", "code", "true", false));
    private final JdbcTemplate db;
    private final ObjectMapper json;

    CompanyTableSnapshots(JdbcTemplate db, ObjectMapper json) { this.db = db; this.json = json; }

    List<CompanyTable> tables() {
        return Arrays.stream(CompanyTableKind.values()).map(kind -> new CompanyTable(kind, rows(kind, null), versions(kind))).toList();
    }

    Optional<CompanyTableVersion> version(CompanyTableKind kind, long id) {
        return versions(kind, id).stream().findFirst();
    }

    private List<CompanyTableVersion> versions(CompanyTableKind kind) {
        return versions(kind, null);
    }

    private List<CompanyTableVersion> versions(CompanyTableKind kind, Long selectedId) {
        var parameters = new ArrayList<Object>(List.of(kind.name(), kind.name()));
        if (selectedId != null) parameters.add(selectedId);
        return db.query("""
                SELECT v.*,m.name AS uploader,
                    (SELECT count(*) FROM assessment a WHERE a.table_versions->>(?::text)=v.id::text) AS used_by
                FROM table_version v LEFT JOIN member m ON m.id=v.uploaded_by
                WHERE v.kind=?
                """ + (selectedId == null ? "" : " AND v.id=?") + " ORDER BY v.id DESC", (rs, i) -> {
            long id = rs.getLong("id");
            var metadata = json.readTree(rs.getString("metadata"));
            return new CompanyTableVersion(id, rs.getString("label"), rs.getString("file_name"),
                    rs.getTimestamp("uploaded_at").toInstant(), rs.getBoolean("active"), rs.getString("uploader"),
                    rs.getString("data_version"), rs.getDate("ref_date") == null ? null : rs.getDate("ref_date").toLocalDate(),
                    rs.getLong("used_by"), rs.getString("file_sha256"), restorable(kind, id, metadata));
        }, parameters.toArray());
    }

    void checkpoint() {
        db.query("SELECT id,kind,metadata::text FROM table_version WHERE active AND kind IN (?,?)", rs -> {
            var metadata = json.readTree(rs.getString("metadata"));
            // 손상되었거나 이미 지난 시점의 스냅샷을 현재 값으로 덮어 보정하지 않는다.
            if (!metadata.has("rollback_snapshot")) seal(CompanyTableKind.valueOf(rs.getString("kind")), rs.getLong("id"));
        }, CompanyTableKind.INDUSTRY_PRESSURE.name(), CompanyTableKind.ISSUE_ACTIVITY.name());
    }

    void seal(Map<String, Long> versions) {
        versions.forEach((kind, id) -> {
            var type = CompanyTableKind.valueOf(kind);
            if (type.restorable()) seal(type, id);
            merge(id, Map.of("workbook_versions", versions));
        });
    }

    private void seal(CompanyTableKind kind, long id) {
        var snapshot = json.createObjectNode();
        snapshot.put("policy", POLICY);
        snapshot.put("kind", kind.name());
        var tables = snapshot.putObject("tables");
        for (var table : specs(kind)) {
            String rows = db.queryForObject("SELECT coalesce(jsonb_agg(to_jsonb(r) ORDER BY " + table.keys()
                    + "),'[]'::jsonb)::text FROM (SELECT " + table.columns() + " FROM " + table.name()
                    + " WHERE " + table.filter() + ") r", String.class);
            tables.set(table.name(), json.readTree(rows));
        }
        snapshot.put("rows", rows(kind, id));
        if (kind == CompanyTableKind.INDUSTRY_PRESSURE) {
            snapshot.put("energyRows", db.queryForObject("SELECT count(*) FROM energy_source_pressure WHERE version_id=?", Long.class, id));
            snapshot.set("isic4_basis", json.readTree(db.queryForObject(
                    "SELECT (metadata->'isic4_basis')::text FROM table_version WHERE id=?", String.class, id)));
        }
        merge(id, Map.of("rollback_snapshot", snapshot, "rollback_sha256", hash(snapshot)));
    }

    private void merge(long id, Map<String, ?> metadata) {
        if (db.update("UPDATE table_version SET metadata=metadata || ?::jsonb WHERE id=?",
                json.writeValueAsString(metadata), id) != 1) throw new IllegalStateException("대조표 이력 저장 실패");
    }

    Map<String, Long> known(String sha, Set<String> kinds) {
        var candidates = db.queryForList("""
                SELECT metadata::text FROM table_version WHERE kind=? AND file_sha256=? ORDER BY id DESC
                """, String.class, CompanyTableKind.INDUSTRY_PRESSURE.name(), sha);
        for (String candidate : candidates) {
            JsonNode ids = json.readTree(candidate).path("workbook_versions");
            Map<String, Long> found = new LinkedHashMap<>();
            for (String name : kinds) {
                var kind = CompanyTableKind.valueOf(name);
                long id = ids.path(name).asLong(0);
                var version = version(kind, id);
                if (version.isEmpty() || !sha.equals(version.get().fileSha256())
                        || (kind.restorable() && !version.get().canActivate())) break;
                found.put(name, id);
            }
            if (found.size() == kinds.size()) return Map.copyOf(found);
        }
        return Map.of();
    }

    boolean seen(String sha) {
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM table_version WHERE file_sha256=? AND kind IN (?,?,?))
                """, Boolean.class, sha, CompanyTableKind.INDUSTRY_PRESSURE.name(),
                CompanyTableKind.ISSUE_ACTIVITY.name(), CompanyTableKind.FRAMEWORK_INDICATOR.name()));
    }

    void describe(Map<String, Long> versions, String label, String fileName, Long uploadedBy) {
        versions.values().forEach(id -> {
            if (db.update("UPDATE table_version SET label=?,file_name=?,uploaded_by=? WHERE id=?",
                    label, fileName, uploadedBy, id) != 1) throw new IllegalStateException("대조표 업로드 이력 저장 실패");
        });
    }

    void restore(CompanyTableKind kind, long id) {
        String value = db.queryForObject("SELECT metadata::text FROM table_version WHERE id=? AND kind=?", String.class, id, kind.name());
        var metadata = json.readTree(value);
        if (!restorable(kind, id, metadata)) throw new IllegalStateException("복원할 대조표 근거가 없습니다");
        var tables = metadata.path("rollback_snapshot").path("tables");
        for (var table : specs(kind)) {
            var rows = tables.path(table.name());
            if (table.replace()) db.update("DELETE FROM " + table.name() + " WHERE " + table.filter());
            if (rows.isEmpty()) continue;
            var keys = Set.of(table.keys().split(","));
            String changes = Arrays.stream(table.columns().split(",")).filter(column -> !keys.contains(column))
                    .map(column -> column + "=excluded." + column).collect(java.util.stream.Collectors.joining(","));
            int changed = db.update("INSERT INTO " + table.name() + " (" + table.columns() + ") SELECT "
                    + table.columns() + " FROM jsonb_populate_recordset(NULL::" + table.name() + ",?::jsonb)"
                    + " ON CONFLICT (" + table.keys() + ") DO UPDATE SET " + changes, rows.toString());
            if (changed != rows.size()) throw new IllegalStateException("대조표 복원 건수 불일치");
        }
    }

    private boolean restorable(CompanyTableKind kind, long id, JsonNode metadata) {
        if (!kind.restorable()) return false;
        var snapshot = metadata.path("rollback_snapshot");
        if (!POLICY.equals(snapshot.path("policy").asString()) || !kind.name().equals(snapshot.path("kind").asString())
                || !hash(snapshot).equals(metadata.path("rollback_sha256").asString())
                || snapshot.path("rows").asLong(-1) != rows(kind, id) || snapshot.path("rows").asLong(0) <= 0) return false;
        if (kind == CompanyTableKind.INDUSTRY_PRESSURE && snapshot.path("energyRows").asLong(-1)
                != db.queryForObject("SELECT count(*) FROM energy_source_pressure WHERE version_id=?", Long.class, id)) return false;
        if (kind == CompanyTableKind.INDUSTRY_PRESSURE && (!snapshot.path("isic4_basis").isObject()
                || !snapshot.path("isic4_basis").equals(metadata.path("isic4_basis")))) return false;
        var tables = snapshot.path("tables");
        if (!tables.isObject() || tables.size() != specs(kind).size()) return false;
        for (var table : specs(kind)) {
            var rows = tables.path(table.name());
            if (!rows.isArray()) return false;
            Set<List<String>> seen = new HashSet<>();
            for (var row : rows) {
                if (!row.isObject() || !row.propertyNames().equals(table.columnSet())) return false;
                var key = Arrays.stream(table.keys().split(",")).map(column -> row.path(column).asString()).toList();
                if (key.stream().anyMatch(value -> value == null || value.isBlank()) || !seen.add(key)) return false;
            }
        }
        return true;
    }

    private long rows(CompanyTableKind kind, Long id) {
        if (kind == CompanyTableKind.FRAMEWORK_INDICATOR)
            return db.queryForObject("SELECT count(*) FROM indicator WHERE active", Long.class);
        String table = kind == CompanyTableKind.INDUSTRY_PRESSURE ? "industry_pressure" : "issue_activity";
        if (id != null) return db.queryForObject("SELECT count(*) FROM " + table + " WHERE version_id=?", Long.class, id);
        return db.queryForObject("SELECT count(*) FROM " + table
                + " WHERE version_id=(SELECT id FROM table_version WHERE kind=? AND active ORDER BY id DESC LIMIT 1)", Long.class, kind.name());
    }

    private List<Table> specs(CompanyTableKind kind) { return kind == CompanyTableKind.INDUSTRY_PRESSURE ? PRESSURE : ACTIVITY; }

    private String hash(JsonNode value) { return CompanyWorkbookFingerprint.sha256(json.writeValueAsBytes(canonical(value))); }

    private JsonNode canonical(JsonNode value) {
        if (value.isObject()) {
            ObjectNode sorted = json.createObjectNode();
            value.propertyNames().stream().sorted().forEach(key -> sorted.set(key, canonical(value.path(key))));
            return sorted;
        }
        if (value.isArray()) {
            var rows = json.createArrayNode();
            value.forEach(row -> rows.add(canonical(row)));
            return rows;
        }
        return value;
    }
}
