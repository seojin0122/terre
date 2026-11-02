package kr.terre.domain.reference.infrastructure.repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import kr.terre.domain.reference.model.CompanyWorkbookData;
import kr.terre.domain.reference.model.CompanyTable;
import kr.terre.domain.reference.model.CompanyTableKind;
import kr.terre.domain.reference.model.CompanyTableVersion;
import kr.terre.domain.reference.model.IndustryMappingWorkbook;
import kr.terre.domain.reference.model.IndustryMappingVersion;
import kr.terre.domain.reference.model.PriorityThresholds;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 대조표 전체를 한 트랜잭션에서 일괄 저장한다. 버전 활성화는 공시 지표까지 저장한 뒤 호출한다. */
@Repository
public class JdbcCompanyWorkbookApplyRepository implements CompanyWorkbookApplyRepository {
    private static final String INDUSTRY_PRESSURE = "INDUSTRY_PRESSURE";
    private static final String ISSUE_ACTIVITY = "ISSUE_ACTIVITY";
    private static final String FRAMEWORK_INDICATOR = "FRAMEWORK_INDICATOR";
    private static final String SOURCE = "회사 대조표(초안)";
    private static final String MAPPING = "INDUSTRY_MAPPING";
    private static final String MAPPING_POLICY = "107-2";
    private static final Map<String, String> MAPPING_SOURCES = Map.of(
            "ksic", "KSIC Rev.11 / 시행일 2024-07-01",
            "isic", "ISIC Rev.5",
            "correspondence", "ISIC Rev.4 → Rev.5 Correspondence Table / 2025-01-17 업데이트본",
            "mappingMethod", "KSIC Rev.11 → ISIC Rev.4 공식 연계표 → UN ISIC Rev.4 → Rev.5 Correspondence Table",
            "dataset", "공식 자료를 연결한 Terre 2.0용 파생 매핑 데이터");
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final CompanyTableSnapshots tables;

    public JdbcCompanyWorkbookApplyRepository(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
        this.tables = new CompanyTableSnapshots(db, json);
    }

    @Override
    public void lock() {
        // 같은 DB에서 동시에 기동해도 같은 파일이 두 번 적용되지 않게 트랜잭션 종료까지 기다린다.
        db.queryForObject("SELECT pg_advisory_xact_lock(?)", Object.class, 8_045_107_080L);
    }

    @Override
    public boolean isCurrent(String sha256, Set<String> kinds) {
        Map<String, List<String>> active = new LinkedHashMap<>();
        db.query("SELECT kind, file_sha256 FROM table_version WHERE active = ?", rs -> {
            active.computeIfAbsent(rs.getString("kind"), key -> new ArrayList<>()).add(rs.getString("file_sha256"));
        }, true);
        return !kinds.isEmpty() && kinds.stream().allMatch(kind -> {
            List<String> hashes = active.getOrDefault(kind, List.of());
            return hashes.size() == 1 && sha256.equals(hashes.get(0));
        });
    }

    @Override
    public boolean hasActive(String kind) {
        Long count = db.queryForObject("SELECT count(*) FROM table_version WHERE kind = ? AND active = ?",
                Long.class, kind, true);
        return count != null && count > 0;
    }

    @Override
    public Set<String> mappingIndustryCodes() {
        return new HashSet<>(db.queryForList("SELECT code FROM industry WHERE scheme = ?", String.class, "KSIC11"));
    }

    @Override
    public boolean isCurrentMapping(String sha256) {
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM table_version
                    WHERE kind = ? AND active AND file_sha256 = ? AND metadata->>'policy' = ?)
                """, Boolean.class, MAPPING, sha256, MAPPING_POLICY));
    }

    @Override
    public List<IndustryMappingVersion> mappingVersions() {
        return versionQuery("", List.of());
    }

    @Override
    public Optional<IndustryMappingVersion> mappingVersion(long id) {
        return versionQuery("AND id = ?", List.of(id)).stream().findFirst();
    }

    @Override
    public Optional<IndustryMappingVersion> mappingVersionBySha(String sha256) {
        return versionQuery("AND file_sha256 = ? AND metadata->>'policy' = ?",
                List.of(sha256, MAPPING_POLICY)).stream().filter(IndustryMappingVersion::canActivate).findFirst();
    }

    private List<IndustryMappingVersion> versionQuery(String condition, List<Object> arguments) {
        var parameters = new ArrayList<Object>();
        parameters.add(MAPPING);
        parameters.addAll(arguments);
        return db.query("""
                SELECT id,label,file_name,file_sha256,uploaded_at,active,metadata::text AS metadata
                FROM table_version WHERE kind = ?
                """ + condition + " ORDER BY id DESC", this::toMappingVersion, parameters.toArray());
    }

    private IndustryMappingVersion toMappingVersion(ResultSet row, int ignored) throws SQLException {
        JsonNode metadata = json.readTree(row.getString("metadata"));
        var snapshot = mappingSnapshot(metadata);
        var counts = snapshot.map(this::mappingCounts).orElseGet(() -> legacyMappingCounts(metadata));
        Map<String, String> sources = new LinkedHashMap<>();
        metadata.path("source_versions").properties()
                .forEach(source -> sources.put(source.getKey(), source.getValue().asString()));
        return new IndustryMappingVersion(row.getLong("id"), row.getString("label"), row.getString("file_name"),
                row.getString("file_sha256"), row.getTimestamp("uploaded_at").toInstant(), row.getBoolean("active"),
                sources, counts.rows(), counts.industries(), counts.candidates(), counts.automatic(), counts.review(),
                snapshot.isPresent());
    }

    private boolean hasOfficialMapping() {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM table_version WHERE kind = ?)", Boolean.class, MAPPING));
    }

    @Override
    public long saveMapping(IndustryMappingWorkbook input, String sha256, String label, String fileName, Long uploadedBy) {
        var data = checkedMapping(input);
        var previous = db.queryForList("""
                SELECT (metadata->'isic4_basis')::text FROM table_version
                WHERE kind = ? ORDER BY id DESC LIMIT 1
                """, String.class, MAPPING);
        String basis;
        if (previous.isEmpty()) {
            basis = currentIsic4Basis();
        } else {
            basis = previous.get(0);
            if (basis == null || "null".equals(basis)) {
                throw new IllegalStateException("기존 국제 업종 근거 이력을 확인할 수 없습니다");
            }
        }
        // 기존 ENCORE 근거는 당시 코드·명칭과 함께 보존하고 새 ISIC5 링크에 복사하지 않는다.
        var counts = mappingCounts(data);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("policy", MAPPING_POLICY);
        metadata.put("source_versions", MAPPING_SOURCES);
        metadata.put("source_paths", data.paths());
        metadata.put("isic4_basis", json.readTree(basis));
        metadata.put("mapping_snapshot", data);
        metadata.put("file_name", fileName);
        metadata.put("row_count", counts.rows());
        metadata.put("industry_count", counts.industries());
        metadata.put("candidate_count", counts.candidates());
        metadata.put("auto_mapped_count", counts.automatic());
        metadata.put("requires_activity_detail_count", counts.review());
        saveIndustryLinks(data.isics(), data.links(), data.industries().keySet(), 5);
        return Objects.requireNonNull(db.queryForObject("""
                INSERT INTO table_version (kind, label, file_name, uploaded_by, active, data_version, file_sha256, uploaded_at, metadata)
                VALUES (?, ?, ?, ?, ?, ?, ?, now(), ?::jsonb) RETURNING id
                """, Long.class, MAPPING, label, fileName, uploadedBy, false, "KSIC11-ISIC5", sha256, json.writeValueAsString(metadata)));
    }

    @Override
    public void restoreMapping(long id) {
        var records = db.queryForList("SELECT metadata::text FROM table_version WHERE id = ? AND kind = ?",
                String.class, id, MAPPING);
        if (records.isEmpty()) throw new IllegalArgumentException("국제 업종 연결 이력이 없습니다");
        var snapshot = mappingSnapshot(json.readTree(records.get(0)))
                .orElseThrow(() -> new IllegalStateException("복원할 수 있는 국제 업종 연결 스냅샷이 없습니다"));
        var data = checkedMapping(snapshot);
        saveIndustryLinks(data.isics(), data.links(), data.industries().keySet(), 5);
    }

    private IndustryMappingWorkbook checkedMapping(IndustryMappingWorkbook input) {
        var data = input.validated();
        if (!data.ok() || data.industries().isEmpty() || data.links().isEmpty()) {
            throw new IllegalArgumentException("국제 업종 연결 자료의 검증이 필요합니다");
        }
        if (!mappingIndustryCodes().equals(data.industries().keySet())) {
            throw new IllegalStateException("공식 매핑과 현재 KSIC 업종 목록이 일치하지 않습니다");
        }
        return data;
    }

    private Optional<IndustryMappingWorkbook> mappingSnapshot(JsonNode metadata) {
        if (!MAPPING_POLICY.equals(metadata.path("policy").asString()) || !metadata.path("mapping_snapshot").isObject()) {
            return Optional.empty();
        }
        try {
            var data = json.readValue(metadata.path("mapping_snapshot").toString(), IndustryMappingWorkbook.class).validated();
            return data.ok() && !data.industries().isEmpty() && !data.links().isEmpty() ? Optional.of(data) : Optional.empty();
        } catch (RuntimeException e) {
            // 원본 값이 들어갈 수 있는 역직렬화 오류를 관리자 응답이나 로그에 전달하지 않는다.
            return Optional.empty();
        }
    }

    private MappingCounts mappingCounts(IndustryMappingWorkbook data) {
        Map<String, Set<String>> candidates = new LinkedHashMap<>();
        data.links().forEach(link -> candidates.computeIfAbsent(link.ksicCode(), code -> new HashSet<>()).add(link.isicCode()));
        return mappingCounts(data.paths().size(), candidates);
    }

    private MappingCounts legacyMappingCounts(JsonNode metadata) {
        Map<String, Set<String>> candidates = new LinkedHashMap<>();
        var paths = metadata.path("source_paths");
        if (!paths.isArray()) return new MappingCounts(0, 0, 0, 0, 0);
        for (var path : paths) {
            if (path.path("ksicCode").isString() && path.path("isic5Code").isString()) {
                candidates.computeIfAbsent(path.path("ksicCode").asString(), code -> new HashSet<>())
                        .add(path.path("isic5Code").asString());
            }
        }
        return mappingCounts(paths.size(), candidates);
    }

    private MappingCounts mappingCounts(int rows, Map<String, Set<String>> candidates) {
        return new MappingCounts(rows, candidates.size(), candidates.values().stream().mapToInt(Set::size).sum(),
                (int) candidates.values().stream().filter(values -> values.size() == 1).count(),
                (int) candidates.values().stream().filter(values -> values.size() > 1).count());
    }

    private record MappingCounts(int rows, int industries, int candidates, int automatic, int review) {}

    @Override
    public Map<String, Set<String>> activeEnergyPressureCodes() {
        Map<String, Set<String>> codes = new LinkedHashMap<>();
        db.query("""
                SELECT e.code, p.pressure_code FROM energy_source e
                JOIN energy_source_pressure p ON p.source_code = e.code
                WHERE p.version_id = (SELECT id FROM table_version WHERE kind = ? AND active = ?
                                      ORDER BY uploaded_at DESC, id DESC LIMIT 1)
                """, rs -> {
            codes.computeIfAbsent(rs.getString("code"), key -> new HashSet<>()).add(rs.getString("pressure_code"));
        }, INDUSTRY_PRESSURE, true);
        return codes;
    }

    @Override
    public Map<String, Long> save(CompanyWorkbookData data, String sha256, Set<String> presentSheets) {
        boolean suppliedLinks = presentSheets.contains("04") && !data.industryLinks().isEmpty();
        String basis = suppliedLinks ? suppliedIsic4Basis(data) : inheritedIsic4Basis();
        String pressureMetadata = json.writeValueAsString(Map.of("isic4_basis", json.readTree(basis)));
        saveRules(data.rules());
        savePressures(data);
        saveIndustries(data);
        if (suppliedLinks && !hasOfficialMapping()) {
            saveIndustryLinks(data.isics(), data.industryLinks(),
                    data.industries().stream().map(CompanyWorkbookData.Industry::code).collect(java.util.stream.Collectors.toSet()), 4);
        }
        Map<String, Long> versions = new LinkedHashMap<>();
        long industryVersion = newVersion(INDUSTRY_PRESSURE, data, sha256, pressureMetadata);
        versions.put(INDUSTRY_PRESSURE, industryVersion);
        saveIndustryPressures(industryVersion, data);
        if (presentSheets.contains("05") && !data.energySources().isEmpty()) {
            saveEnergySources(industryVersion, data);
        } else {
            // 선택 시트가 빠져도 새 버전에 기존 발전원 압력을 이어서 쓴다.
            db.update("""
                    INSERT INTO energy_source_pressure (version_id, source_code, pressure_code, level)
                    SELECT ?, source_code, pressure_code, level FROM energy_source_pressure
                    WHERE version_id = (SELECT id FROM table_version WHERE kind = ? AND active = ?
                                        ORDER BY uploaded_at DESC, id DESC LIMIT 1)
                    """, industryVersion, INDUSTRY_PRESSURE, true);
        }
        long issueVersion = newVersion(ISSUE_ACTIVITY, data, sha256, "{}");
        versions.put(ISSUE_ACTIVITY, issueVersion);
        saveIssuesAndActivities(issueVersion, data);
        if (!data.indicators().isEmpty()) {
            versions.put(FRAMEWORK_INDICATOR, newVersion(FRAMEWORK_INDICATOR, data, sha256, "{}"));
        }
        return Map.copyOf(versions);
    }

    @Override
    public void activate(Map<String, Long> versions) {
        versions.forEach((kind, id) -> {
            // 활성 종류의 유일 제약이 행 갱신 순서에 영향을 받지 않도록 기존 버전을 먼저 내린다.
            db.update("UPDATE table_version SET active = ? WHERE kind = ? AND active = ?", false, kind, true);
            if (db.update("UPDATE table_version SET active = ? WHERE id = ? AND kind = ?", true, id, kind) != 1) {
                throw new IllegalStateException("활성화할 대조표 버전이 없습니다");
            }
        });
    }

    @Override public List<CompanyTable> tables() { return tables.tables(); }
    @Override public Optional<CompanyTableVersion> tableVersion(CompanyTableKind kind, long id) { return tables.version(kind, id); }
    @Override public void sealTables(Map<String, Long> versions) { tables.seal(versions); }
    @Override public Map<String, Long> knownWorkbook(String sha256, Set<String> kinds) { return tables.known(sha256, kinds); }
    @Override public boolean seenWorkbook(String sha256) { return tables.seen(sha256); }
    @Override public void describeTables(Map<String, Long> versions, String label, String fileName, Long uploadedBy) {
        tables.describe(versions, label, fileName, uploadedBy);
    }

    @Override
    public void checkpointActiveTables() {
        if (Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM table_version WHERE kind=? AND active
                    AND NOT jsonb_exists(metadata,'isic4_basis'))
                """, Boolean.class, INDUSTRY_PRESSURE))) {
            String basis = inheritedIsic4Basis();
            db.update("""
                    UPDATE table_version SET metadata=metadata || jsonb_build_object('isic4_basis',?::jsonb)
                    WHERE kind=? AND active AND NOT jsonb_exists(metadata,'isic4_basis')
                    """, basis, INDUSTRY_PRESSURE);
        }
        tables.checkpoint();
    }

    @Override
    public void restoreTable(CompanyTableKind kind, long id) {
        tables.restore(kind, id);
        if (kind != CompanyTableKind.INDUSTRY_PRESSURE || hasOfficialMapping()) return;
        var metadata = json.readTree(db.queryForObject("SELECT metadata::text FROM table_version WHERE id=?", String.class, id));
        var basis = metadata.path("isic4_basis");
        if (!basis.path("isics").isArray() || !basis.path("links").isArray()) {
            throw new IllegalStateException("복원할 국제 업종 근거가 없습니다");
        }
        var isics = new ArrayList<CompanyWorkbookData.Isic>();
        var links = new ArrayList<CompanyWorkbookData.IndustryLink>();
        for (var row : basis.path("isics")) isics.add(new CompanyWorkbookData.Isic(
                row.path("code").asString(), nullable(row, "name_ko"), nullable(row, "name_en"), null));
        for (var row : basis.path("links")) links.add(new CompanyWorkbookData.IndustryLink(
                row.path("industry_code").asString(), row.path("isic_code").asString(), nullable(row, "encore_match"),
                nullable(row, "encore_row_id"), nullable(row, "version"), nullable(row, "ref_date") == null ? null
                        : java.time.LocalDate.parse(row.path("ref_date").asString()), null));
        saveIndustryLinks(isics, links, mappingIndustryCodes(), 4);
    }

    private static String nullable(JsonNode row, String key) {
        return row.path(key).isNull() || row.path(key).isMissingNode() ? null : row.path(key).asString();
    }

    @Override
    public void recordWorkbookUpload(long memberId, String fileName, long size, boolean saved, Integer rows, String message) {
        db.update("""
                INSERT INTO upload_log(kind,file_name,size_bytes,uploaded_by,saved,rows_saved,message)
                VALUES('COMPANY_TABLES',?,?,?,?,?,?)
                """, fileName, size, memberId, saved, rows, message);
    }

    @Override
    public Map<String, Long> activeVersionIds() {
        Map<String, Long> versions = new LinkedHashMap<>();
        db.query("""
                SELECT kind,id FROM table_version WHERE active AND kind IN (?,?,?,?) ORDER BY kind
                """, rs -> {
            if (versions.put(rs.getString("kind"), rs.getLong("id")) != null)
                throw new IllegalStateException("같은 계열의 활성 버전이 여러 개입니다");
        }, INDUSTRY_PRESSURE, ISSUE_ACTIVITY, FRAMEWORK_INDICATOR, MAPPING);
        return Map.copyOf(versions);
    }

    private long newVersion(String kind, CompanyWorkbookData data, String sha256, String metadata) {
        return Objects.requireNonNull(db.queryForObject("""
                INSERT INTO table_version (kind, label, active, data_version, ref_date, file_sha256, metadata)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb) RETURNING id
                """, Long.class, kind, "회사 대조표 초안", false, data.dataVersion(),
                data.refDate() == null ? null : Date.valueOf(data.refDate()), sha256, metadata));
    }

    /** 현재 ISIC5 후보와 분리해 이번 압력 파일의 ISIC4·ENCORE 근거를 기록한다. */
    private String suppliedIsic4Basis(CompanyWorkbookData data) {
        var basis = json.createObjectNode();
        var isics = basis.putArray("isics");
        for (var isic : data.isics()) {
            var row = isics.addObject();
            row.put("code", isic.code());
            row.put("name_ko", isic.nameKo());
            row.put("name_en", isic.nameEn());
            row.put("revision", 4);
        }
        var links = basis.putArray("links");
        for (var link : data.industryLinks()) {
            var row = links.addObject();
            row.put("industry_code", link.ksicCode());
            row.put("isic_code", link.isicCode());
            row.put("encore_match", link.encoreMatch());
            row.put("encore_row_id", link.encoreRowId());
            row.put("version", link.version());
            row.put("ref_date", link.refDate() == null ? null : link.refDate().toString());
        }
        return json.writeValueAsString(basis);
    }

    private String inheritedIsic4Basis() {
        var active = db.query("""
                SELECT id, (metadata->'isic4_basis')::text AS basis FROM table_version
                WHERE kind = ? AND active = ? ORDER BY uploaded_at DESC, id DESC LIMIT 1
                """, (rs, row) -> new BasisRecord(rs.getLong("id"), rs.getString("basis")), INDUSTRY_PRESSURE, true);
        if (!active.isEmpty() && active.get(0).value() != null && !"null".equals(active.get(0).value())) {
            return active.get(0).value();
        }
        var original = db.query("""
                SELECT id, (metadata->'isic4_basis')::text AS basis FROM table_version
                WHERE kind = ? ORDER BY id LIMIT 1
                """, (rs, row) -> new BasisRecord(rs.getLong("id"), rs.getString("basis")), MAPPING);
        if (original.isEmpty()) {
            return currentIsic4Basis();
        }
        // 전환 뒤 유실된 새 압력 근거를 최초 전환 당시 근거로 추측하지 않는다.
        var first = original.get(0);
        if ((!active.isEmpty() && active.get(0).id() > first.id())
                || first.value() == null || "null".equals(first.value())) {
            throw new IllegalStateException("승계할 국제 업종 근거가 없습니다. 04 시트를 함께 제공해 주세요");
        }
        return first.value();
    }

    private String currentIsic4Basis() {
        return db.queryForObject("""
                SELECT jsonb_build_object(
                    'isics', coalesce((SELECT jsonb_agg(to_jsonb(i) ORDER BY i.code) FROM isic i
                                       WHERE i.revision = 4), '[]'::jsonb),
                    'links', coalesce((SELECT jsonb_agg(to_jsonb(l) ORDER BY l.industry_code, l.isic_code)
                                       FROM industry_isic l JOIN isic i ON i.code = l.isic_code
                                       WHERE i.revision = 4), '[]'::jsonb))::text
                """, String.class);
    }

    private record BasisRecord(long id, String value) {}

    private void saveRules(CompanyWorkbookData.Rules rules) {
        rules.levelScores().forEach((code, score) ->
                db.update("UPDATE pressure_level SET score = ? WHERE code = ?", score, code));
        rules.locationScores().forEach((code, score) ->
                db.update("UPDATE location_level SET score = ? WHERE code = ?", score, code));
        if (!rules.matrix().isEmpty()) {
            db.update("DELETE FROM priority_matrix");
            List<Object[]> rows = new ArrayList<>();
            rules.matrix().forEach((pressure, locations) -> locations.forEach((location, group) ->
                    rows.add(new Object[]{pressure, location, group})));
            db.batchUpdate("INSERT INTO priority_matrix (pressure_level, location_level, group_code) VALUES (?, ?, ?)", rows);
        }
        PriorityThresholds.of(rules).forEach((key, value) -> db.update("""
                INSERT INTO app_setting (key, value) VALUES (?, ?)
                ON CONFLICT (key) DO UPDATE SET value = excluded.value
                """, key, value.toString()));
    }

    private void savePressures(CompanyWorkbookData data) {
        List<Object[]> rows = new ArrayList<>();
        int sort = 0;
        for (var pressure : data.pressures()) {
            rows.add(new Object[]{pressure.code(), pressure.name(), blankToNull(pressure.encoreName()),
                    blankToNull(pressure.driver()), ++sort, "ENCORE"});
        }
        db.batchUpdate("""
                INSERT INTO pressure_type (code, name, encore_name, driver, sort, scheme) VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (code) DO UPDATE SET name = excluded.name,
                    encore_name = coalesce(excluded.encore_name, pressure_type.encore_name),
                    driver = coalesce(excluded.driver, pressure_type.driver), sort = excluded.sort, scheme = excluded.scheme
                """, rows);
    }

    private void saveIndustries(CompanyWorkbookData data) {
        List<Object[]> rows = new ArrayList<>();
        for (var industry : data.industries()) {
            rows.add(new Object[]{industry.code(), industry.name(), "KSIC 11차", "KSIC11", industry.encoreRows(),
                    industry.energyMode(), industry.energySource(), industry.aggNote()});
        }
        db.batchUpdate("""
                INSERT INTO industry (code, name, source, scheme, encore_rows, energy_mode, energy_source, agg_note)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (code) DO UPDATE SET name = excluded.name, source = excluded.source, scheme = excluded.scheme,
                    encore_rows = excluded.encore_rows, energy_mode = excluded.energy_mode,
                    energy_source = excluded.energy_source, agg_note = excluded.agg_note
                """, rows);
    }

    private void saveIndustryLinks(List<CompanyWorkbookData.Isic> isics, List<CompanyWorkbookData.IndustryLink> industryLinks,
                                   Set<String> industryCodes, int revision) {
        if (!isics.isEmpty()) {
            var arguments = new ArrayList<Object>();
            arguments.add(revision);
            isics.forEach(isic -> arguments.add(isic.code()));
            String placeholders = String.join(",", java.util.Collections.nCopies(isics.size(), "?"));
            var referringIndustries = db.queryForList("""
                    SELECT DISTINCT l.industry_code FROM industry_isic l JOIN isic i ON i.code = l.isic_code
                    WHERE i.revision <> ? AND i.code IN (
                    """ + placeholders + ")", String.class, arguments.toArray());
            if (referringIndustries.stream().anyMatch(code -> !industryCodes.contains(code))) {
                throw new IllegalStateException("차수가 바뀌는 국제 업종에 적용 범위 밖의 참조가 있습니다");
            }
        }
        List<Object[]> names = new ArrayList<>();
        for (var isic : isics) {
            names.add(new Object[]{isic.code(), blankToNull(isic.nameKo()), blankToNull(isic.nameEn()), revision});
        }
        db.batchUpdate("""
                INSERT INTO isic (code, name_ko, name_en, revision) VALUES (?, ?, ?, ?)
                ON CONFLICT (code) DO UPDATE SET
                    name_ko = CASE WHEN excluded.revision = isic.revision
                        THEN coalesce(excluded.name_ko, isic.name_ko) ELSE excluded.name_ko END,
                    name_en = CASE WHEN excluded.revision = isic.revision
                        THEN coalesce(excluded.name_en, isic.name_en) ELSE excluded.name_en END,
                    revision = excluded.revision
                """, names);
        // 업종 행은 사업장의 외래키로 쓰이므로 지우지 않고 이번 파일 범위의 연결만 바꾼다.
        db.batchUpdate("DELETE FROM industry_isic WHERE industry_code = ?",
                industryCodes.stream().map(code -> new Object[]{code}).toList());
        List<Object[]> links = new ArrayList<>();
        for (var link : industryLinks) {
            links.add(new Object[]{link.ksicCode(), link.isicCode(), link.encoreMatch(), link.encoreRowId(), link.version(),
                    link.refDate() == null ? null : Date.valueOf(link.refDate())});
        }
        db.batchUpdate("""
                INSERT INTO industry_isic (industry_code, isic_code, encore_match, encore_row_id, version, ref_date)
                VALUES (?, ?, ?, ?, ?, ?)
                """, links);
    }

    private void saveIndustryPressures(long version, CompanyWorkbookData data) {
        Map<String, Integer> scores = new LinkedHashMap<>();
        db.query("SELECT code, score FROM pressure_level", rs -> {
            scores.put(rs.getString("code"), rs.getInt("score"));
        });
        List<Object[]> rows = new ArrayList<>();
        for (var industry : data.industries()) {
            industry.levels().forEach((pressure, level) ->
                    rows.add(new Object[]{version, industry.code(), pressure, level,
                            "ND".equals(level) ? null : scores.get(level), SOURCE}));
        }
        db.batchUpdate("""
                INSERT INTO industry_pressure (version_id, industry_code, pressure_code, level, score, source)
                VALUES (?, ?, ?, ?, ?, ?)
                """, rows);
    }

    private void saveEnergySources(long version, CompanyWorkbookData data) {
        List<Object[]> sources = new ArrayList<>();
        List<Object[]> levels = new ArrayList<>();
        for (var source : data.energySources()) {
            sources.add(new Object[]{source.code(), source.name(), source.encoreActivity(), source.sort()});
            source.levels().forEach((pressure, level) -> levels.add(new Object[]{version, source.code(), pressure, level}));
        }
        db.batchUpdate("""
                INSERT INTO energy_source (code, name, encore_activity, sort) VALUES (?, ?, ?, ?)
                ON CONFLICT (code) DO UPDATE SET name = excluded.name, encore_activity = excluded.encore_activity,
                    sort = excluded.sort
                """, sources);
        db.batchUpdate("""
                INSERT INTO energy_source_pressure (version_id, source_code, pressure_code, level) VALUES (?, ?, ?, ?)
                """, levels);
    }

    private void saveIssuesAndActivities(long version, CompanyWorkbookData data) {
        List<Object[]> issues = new ArrayList<>();
        for (var issue : data.issues()) {
            issues.add(new Object[]{issue.code(), issue.name(), "{" + String.join(",", issue.pressureCodes()) + "}",
                    "ENCORE", issue.locationNote(), issue.sort()});
        }
        db.batchUpdate("""
                INSERT INTO issue_type (code, name, pressure_codes, scheme, location_note, sort)
                VALUES (?, ?, ?::varchar[], ?, ?, ?)
                ON CONFLICT (code) DO UPDATE SET name = excluded.name, pressure_codes = excluded.pressure_codes,
                    scheme = excluded.scheme, location_note = excluded.location_note, sort = excluded.sort
                """, issues);
        List<Object[]> activities = new ArrayList<>();
        List<Object[]> links = new ArrayList<>();
        for (var activity : data.activities()) {
            activities.add(new Object[]{activity.code(), activity.name(), activity.groupName(), activity.groupName(), "ENCORE",
                    activity.mitigationStep(), activity.ecosystem(), activity.description(), activity.difficulty(),
                    activity.expectedEffect(), activity.execAvailable(), activity.basis()});
            links.add(new Object[]{version, activity.issueCode(), activity.code(), 1, SOURCE});
        }
        db.batchUpdate("""
                INSERT INTO activity_type (code, name, group_code, group_name, scheme, mitigation_step, ecosystem,
                    description, difficulty, expected_effect, exec_available, basis) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (code) DO UPDATE SET name = excluded.name, group_code = excluded.group_code,
                    group_name = excluded.group_name, scheme = excluded.scheme, mitigation_step = excluded.mitigation_step,
                    ecosystem = excluded.ecosystem, description = excluded.description, difficulty = excluded.difficulty,
                    expected_effect = excluded.expected_effect, exec_available = excluded.exec_available, basis = excluded.basis
                """, activities);
        db.batchUpdate("""
                INSERT INTO issue_activity (version_id, issue_code, activity_code, fit_score, source) VALUES (?, ?, ?, ?, ?)
                """, links);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
