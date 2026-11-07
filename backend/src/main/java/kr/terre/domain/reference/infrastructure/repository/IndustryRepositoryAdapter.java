package kr.terre.domain.reference.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.reference.infrastructure.entity.IndustryEntity;
import kr.terre.domain.reference.model.IndustryMapping;
import kr.terre.domain.reference.model.IndustryMapping.Candidate;
import kr.terre.domain.reference.model.IndustryMapping.Provenance;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
import kr.terre.domain.reference.model.IndustryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 업종·압력 근거·ISIC5 후보·적용 출처를 나눠 읽어 하나로 조립한다.
 *
 * <p>넷은 같은 시점의 값이어야 한다 — 읽는 도중 관리자가 대조표 버전을 바꾸면 압력 근거는 옛 버전,
 * 출처는 새 버전이 섞인다. 그래서 호출하는 쪽({@code IndustryQueryService})이 한 트랜잭션으로 묶는다.
 * {@code search()} 만은 집계된 JSON 안을 뒤져야 해서 예전처럼 한 SQL({@link #CLASSIFICATIONS})로 읽는다.
 */
@Component
@RequiredArgsConstructor
class IndustryRepositoryAdapter implements IndustryRepository {
    private final IndustryJpaRepository jpa;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    // 업종 하나를 읽을 때는 네 걸음으로 나눈다. 아래 CLASSIFICATIONS 는 search() 전용으로 남는다 —
    // search() 가 집계된 JSON 안을 jsonb_array_elements 로 뒤져야 해서 집계를 Java 로 못 옮긴다.
    //
    //   1단계 READ_MAPPING_CONTEXT  지금 어느 대조표를 보고 있나 (업종과 무관, 한 번)
    //   2단계 READ_INDUSTRY         업종 기본 정보
    //   3단계 READ_PRESSURE_ISICS   압력 근거 ISIC4 (한 줄에 하나씩)
    //   4단계 READ_CANDIDATE_ISICS  ISIC5 후보 (한 줄에 하나씩)
    //
    // 3·4단계의 jsonb_agg 는 없앴다. 줄을 그대로 받아 Java 가 목록으로 만든다.

    /** 1·3단계가 함께 쓰는 WITH 절. 활성 매핑 대조표와 ISIC4 기준(basis)을 고른다. */
    private static final String CONTEXT_CTE = """
            WITH latest_mapping AS (
                SELECT id,label,file_sha256,metadata->'source_versions' AS sources
                FROM table_version WHERE kind='INDUSTRY_MAPPING' AND active ORDER BY id DESC LIMIT 1
            ), first_mapping AS (
                SELECT id,metadata->'isic4_basis' AS basis
                FROM table_version WHERE kind='INDUSTRY_MAPPING' ORDER BY id LIMIT 1
            ), active_pressure AS (
                SELECT id,metadata FROM table_version WHERE kind='INDUSTRY_PRESSURE' AND active
                ORDER BY uploaded_at DESC,id DESC LIMIT 1
            ), context AS MATERIALIZED (
                SELECT m.id AS mapping_id,m.label,m.file_sha256,m.sources,
                    CASE WHEN jsonb_typeof(p.metadata->'isic4_basis')='object' THEN p.metadata->'isic4_basis'
                         WHEN f.id IS NOT NULL AND (p.id IS NULL OR p.id<f.id) THEN f.basis
                         ELSE NULL END AS basis
                FROM (SELECT 1) seed LEFT JOIN latest_mapping m ON true
                LEFT JOIN first_mapping f ON true LEFT JOIN active_pressure p ON true
            )
            """;

    /**
     * 1단계. 업종 기본 정보와 적용 출처(버전·라벨·해시·원본 버전들)를 한 번에 읽는다.
     *
     * <p>출처는 업종과 무관한 값이지만 따로 읽지 않고 여기 붙인다. 업종 하나를 읽는 데 드는
     * 왕복을 줄이기 위해서다 — 보고서 내보내기는 기업의 사업장마다 이 조회를 돈다.
     *
     * <p>조건(코드, 분류체계)은 호출하는 쪽이 붙인다.
     */
    private static final String READ_INDUSTRY_WITH_CONTEXT = CONTEXT_CTE + """
            SELECT i.code,i.name,i.scheme,i.encore_rows,i.energy_mode,
                   c.mapping_id,c.label,c.file_sha256,c.sources::text AS sources
            FROM industry i CROSS JOIN context c WHERE
            """;

    /**
     * 3단계. 압력 근거가 되는 ISIC4 를 한 줄에 하나씩 돌려준다.
     *
     * <p>두 갈래다. 대조표에 ISIC4 기준(basis)이 실려 있으면 그 JSON 의 links 를 쓰고,
     * 기준이 없고 매핑 대조표도 없거나 KSIC11 이 아닌 업종이면 연결표(industry_isic)를 쓴다.
     * 어느 쪽이 적용되는지는 WHERE 조건이 정한다 — 둘 다 해당하지 않으면 빈 목록이다.
     */
    private static final String READ_PRESSURE_ISICS = CONTEXT_CTE + """
            , basis_names AS (
                SELECT value FROM context c CROSS JOIN LATERAL jsonb_array_elements(c.basis->'isics')
            ), basis_links AS (
                SELECT value FROM context c CROSS JOIN LATERAL jsonb_array_elements(c.basis->'links')
            )
            SELECT l.value->>'isic_code' AS code,n.value->>'name_ko' AS name_ko,n.value->>'name_en' AS name_en
            FROM basis_links l LEFT JOIN basis_names n ON n.value->>'code'=l.value->>'isic_code'
            JOIN industry i ON i.code=l.value->>'industry_code' AND i.scheme='KSIC11'
            WHERE i.code=?
            UNION ALL
            SELECT s.code,s.name_ko,s.name_en
            FROM industry_isic l JOIN isic s ON s.code=l.isic_code
            JOIN industry i ON i.code=l.industry_code CROSS JOIN context c
            WHERE s.revision=4 AND (i.scheme<>'KSIC11' OR (c.basis IS NULL AND c.mapping_id IS NULL))
              AND i.code=?
            ORDER BY code
            """;

    /** 4단계. ISIC5 후보를 한 줄에 하나씩 돌려준다. */
    private static final String READ_CANDIDATE_ISICS = """
            SELECT s.code,s.name_ko,s.name_en
            FROM industry_isic l JOIN isic s ON s.code=l.isic_code
            WHERE s.revision=5 AND l.industry_code=?
            ORDER BY s.code
            """;

    private static final String CLASSIFICATIONS = """
            WITH latest_mapping AS (
                SELECT id,label,file_sha256,metadata->'source_versions' AS sources
                FROM table_version WHERE kind='INDUSTRY_MAPPING' AND active ORDER BY id DESC LIMIT 1
            ), first_mapping AS (
                SELECT id,metadata->'isic4_basis' AS basis
                FROM table_version WHERE kind='INDUSTRY_MAPPING' ORDER BY id LIMIT 1
            ), active_pressure AS (
                SELECT id,metadata FROM table_version WHERE kind='INDUSTRY_PRESSURE' AND active
                ORDER BY uploaded_at DESC,id DESC LIMIT 1
            ), context AS MATERIALIZED (
                SELECT m.id AS mapping_id,m.label,m.file_sha256,m.sources,
                    CASE WHEN jsonb_typeof(p.metadata->'isic4_basis')='object' THEN p.metadata->'isic4_basis'
                         WHEN f.id IS NOT NULL AND (p.id IS NULL OR p.id<f.id) THEN f.basis
                         ELSE NULL END AS basis
                FROM (SELECT 1) seed LEFT JOIN latest_mapping m ON true
                LEFT JOIN first_mapping f ON true LEFT JOIN active_pressure p ON true
            ), basis_names AS (
                SELECT value FROM context c CROSS JOIN LATERAL jsonb_array_elements(c.basis->'isics')
            ), basis_links AS (
                SELECT value FROM context c CROSS JOIN LATERAL jsonb_array_elements(c.basis->'links')
            ), pressure_rows AS (
                SELECT l.value->>'industry_code' AS industry_code,l.value->>'isic_code' AS code,
                       n.value->>'name_ko' AS name_ko,n.value->>'name_en' AS name_en
                FROM basis_links l LEFT JOIN basis_names n ON n.value->>'code'=l.value->>'isic_code'
                JOIN industry i ON i.code=l.value->>'industry_code' AND i.scheme='KSIC11'
                UNION ALL
                SELECT l.industry_code,s.code,s.name_ko,s.name_en
                FROM industry_isic l JOIN isic s ON s.code=l.isic_code
                JOIN industry i ON i.code=l.industry_code CROSS JOIN context c
                WHERE s.revision=4 AND (i.scheme<>'KSIC11' OR (c.basis IS NULL AND c.mapping_id IS NULL))
            ), pressure_arrays AS (
                SELECT industry_code,jsonb_agg(jsonb_build_object('code',code,
                    'name',coalesce(nullif(btrim(name_ko),''),nullif(btrim(name_en),''),code),
                    'name_ko',name_ko,'name_en',name_en) ORDER BY code) AS isics
                FROM pressure_rows GROUP BY industry_code
            ), candidate_arrays AS (
                SELECT l.industry_code,jsonb_agg(jsonb_build_object('code',s.code,
                    'title',coalesce(nullif(btrim(s.name_en),''),nullif(btrim(s.name_ko),''),s.code)) ORDER BY s.code) AS candidates
                FROM industry_isic l JOIN isic s ON s.code=l.isic_code WHERE s.revision=5 GROUP BY l.industry_code
            )
            SELECT i.code,i.name,i.scheme,i.encore_rows,i.energy_mode,
                   coalesce(p.isics,'[]'::jsonb)::text AS pressure_isics,
                   coalesce(v.candidates,'[]'::jsonb)::text AS candidates,
                   c.mapping_id,c.label,c.file_sha256,c.sources::text AS sources
            FROM industry i CROSS JOIN context c
            LEFT JOIN pressure_arrays p ON p.industry_code=i.code
            LEFT JOIN candidate_arrays v ON v.industry_code=i.code
            WHERE
            """;

    @Override
    public Optional<IndustryMatch> findByCode(String code) {
        if (code == null || code.isBlank()) return Optional.empty();
        return findOne("i.scheme='KSIC11' AND i.code=?", code);
    }

    @Override
    public Optional<IndustryMatch> findClassificationByCode(String code) {
        if (code == null || code.isBlank()) return Optional.empty();
        return findOne("i.code=?", code);
    }

    /**
     * 업종 하나를 나눠 읽어 조립한다. 묶어 읽던 jsonb_agg 대신 줄을 받아 Java 가 목록으로 만든다.
     *
     * @param condition {@link #READ_INDUSTRY_WITH_CONTEXT} 뒤에 붙일 조건. 물음표 하나에
     *                  {@code code} 가 들어간다.
     */
    private Optional<IndustryMatch> findOne(String condition, String code) {
        // 1) 1단계 — 업종과 적용 출처를 한 번에 읽는다. 업종이 없으면 더 볼 것이 없다.
        List<IndustryRow> industries = db.query(READ_INDUSTRY_WITH_CONTEXT + condition,
                (rs, rowNum) -> new IndustryRow(rs.getString("code"), rs.getString("name"), rs.getString("scheme"),
                        rs.getObject("encore_rows", Integer.class), rs.getString("energy_mode"),
                        rs.getObject("mapping_id", Long.class), rs.getString("label"),
                        rs.getString("file_sha256"), rs.getString("sources")),
                code);
        if (industries.isEmpty()) return Optional.empty();
        IndustryRow industry = industries.get(0);

        // 2) 2단계 — 압력 근거 ISIC4. 이름은 한글 → 영문 → 코드 순으로 고른다.
        List<Isic> pressure = db.query(READ_PRESSURE_ISICS, (rs, rowNum) -> {
            String isicCode = rs.getString("code");
            return new Isic(isicCode, firstNonBlank(rs.getString("name_ko"), rs.getString("name_en"), isicCode), 4);
        }, code, code);

        // 3) 3단계 — ISIC5 후보는 KSIC11 업종에, 그것도 매핑 대조표가 있을 때만 붙는다.
        IndustryMapping mapping = null;
        if ("KSIC11".equals(industry.scheme()) && industry.mappingId() != null) {
            // 후보 이름은 영문 → 한글 → 코드 순이다. 압력 쪽과 순서가 반대인 것은 원래 그렇다.
            List<Candidate> candidates = db.query(READ_CANDIDATE_ISICS, (rs, rowNum) -> {
                String isicCode = rs.getString("code");
                return new Candidate(isicCode,
                        firstNonBlank(rs.getString("name_en"), rs.getString("name_ko"), isicCode));
            }, code);
            mapping = new IndustryMapping(candidates, new Provenance(industry.mappingId(), industry.label(),
                    industry.fileSha256(), sources(industry.sources())));
        }
        return Optional.of(new IndustryMatch(industry.code(), industry.name(), pressure,
                industry.encoreRows(), industry.energyMode(), mapping));
    }

    /** 1단계가 읽은 한 줄. 업종 기본 정보와 그때 적용 중인 매핑 대조표의 출처가 함께 들어 있다. */
    private record IndustryRow(String code, String name, String scheme, Integer encoreRows, String energyMode,
            Long mappingId, String label, String fileSha256, String sources) {
    }

    /**
     * 비어 있지 않은 첫 이름을 골라 앞뒤 공백을 떼고 돌려준다.
     *
     * <p>SQL 의 {@code coalesce(nullif(btrim(name_ko),''),nullif(btrim(name_en),''),code)} 를 대신한다.
     *
     * <p>{@code btrim} 은 공백(U+0020)만 떼지만 {@code strip()}·{@code isBlank()} 는 탭·줄바꿈도 센다.
     * 탭이나 줄바꿈만으로 된 이름이 있으면 결과가 달라지는데, 지금 자료에는 그런 행이 없다
     * (ISIC 515행 중 탭·줄바꿈 포함 0행, 앞뒤 공백 0행).
     *
     * <p>마지막 후보인 코드까지 비어 있으면 빈 문자열이 아니라 {@code null} 을 돌려준다.
     * 원래 SQL 의 {@code coalesce(..., code)} 도 code 가 NULL 이면 NULL 이었고,
     * "없는 값은 null" 이 팀 규칙이다({@code docs/06-backend-ddd.md}).
     */
    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.strip();
        }
        return null;
    }

    @Override
    public Optional<String> findNameByCode(String code) {
        return jpa.findById(code).map(IndustryEntity::getName);
    }

    @Override
    public Optional<String> findEnergyModeByCode(String code) {
        return jpa.findById(code).map(IndustryEntity::getEnergyMode);
    }

    @Override
    public Optional<String> findEnergySourceByCode(String code) {
        return jpa.findById(code).map(IndustryEntity::getEnergySource);
    }

    @Override
    public Optional<String> findSchemeByCode(String code) {
        return jpa.findById(code).map(IndustryEntity::getScheme);
    }

    @Override
    public List<IndustryMatch> search(String keyword, int limit) {
        String escaped = escapeLike(keyword);
        String lower = escaped.toLowerCase(Locale.ROOT);
        return query("""
                i.scheme='KSIC11' AND (
                    i.code LIKE ? || '%' ESCAPE '!' OR i.name LIKE '%' || ? || '%' ESCAPE '!'
                    OR EXISTS (SELECT 1 FROM jsonb_array_elements(coalesce(p.isics,'[]'::jsonb)) old
                        WHERE old->>'code' LIKE ? || '%' ESCAPE '!'
                           OR old->>'name_ko' LIKE '%' || ? || '%' ESCAPE '!'
                           OR lower(old->>'name_en') LIKE '%' || ? || '%' ESCAPE '!')
                    OR (c.mapping_id IS NOT NULL AND EXISTS (
                        SELECT 1 FROM jsonb_array_elements(coalesce(v.candidates,'[]'::jsonb)) candidate
                        WHERE candidate->>'code' LIKE ? || '%' ESCAPE '!'
                           OR lower(candidate->>'title') LIKE '%' || ? || '%' ESCAPE '!'))
                )
                """, List.of(escaped, escaped, escaped, escaped, lower, escaped, lower), limit);
    }

    @Override
    public List<Isic> findIsicsByCode(String code) {
        return findClassificationByCode(code).map(IndustryMatch::isics).orElseGet(List::of);
    }

    private List<IndustryMatch> query(String condition, List<Object> arguments, int limit) {
        var parameters = new ArrayList<>(arguments);
        parameters.add(limit);
        return db.query(CLASSIFICATIONS + condition + " ORDER BY i.code LIMIT ?", this::toMatch, parameters.toArray());
    }

    private IndustryMatch toMatch(ResultSet row, int ignored) throws SQLException {
        var pressure = new ArrayList<Isic>();
        for (var item : json.readTree(row.getString("pressure_isics"))) {
            pressure.add(new Isic(item.path("code").asString(), item.path("name").asString(), 4));
        }
        IndustryMapping mapping = null;
        Long mappingId = row.getObject("mapping_id", Long.class);
        if (mappingId != null && "KSIC11".equals(row.getString("scheme"))) {
            var candidates = new ArrayList<Candidate>();
            for (var item : json.readTree(row.getString("candidates"))) {
                candidates.add(new Candidate(item.path("code").asString(), item.path("title").asString()));
            }
            mapping = new IndustryMapping(candidates, new Provenance(mappingId, row.getString("label"),
                    row.getString("file_sha256"), sources(row.getString("sources"))));
        }
        return new IndustryMatch(row.getString("code"), row.getString("name"), pressure,
                row.getObject("encore_rows", Integer.class), row.getString("energy_mode"), mapping);
    }

    private Map<String, String> sources(String value) {
        if (value == null) return Map.of();
        JsonNode sources = json.readTree(value);
        Map<String, String> result = new LinkedHashMap<>();
        sources.properties().forEach(entry -> result.put(entry.getKey(), entry.getValue().asString()));
        return result;
    }

    private static String escapeLike(String keyword) {
        return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
