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
 * 업종·압력 근거·ISIC5 후보·적용 출처를 같은 SQL 스냅샷에서 읽는다.
 *
 * <p>사업장 등록·수정의 READ_COMMITTED 트랜잭션에서도 여러 SQL을 나눠 읽으면 서로 다른
 * 매핑 세대가 섞일 수 있다. 단건과 검색 모두 각 호출을 한 SQL로 끝낸다.
 */
@Component
@RequiredArgsConstructor
class IndustryRepositoryAdapter implements IndustryRepository {
    private final IndustryJpaRepository jpa;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    /** 활성 매핑 대조표와 ISIC4 기준(basis)을 고른다. */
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

    /** 단건 조회는 해당 코드의 연결만 집계하며 네 결과를 한 문장에서 확정한다. */
    private static final String SINGLE_CLASSIFICATION = CONTEXT_CTE + """
            , basis_names AS (
                SELECT value FROM context c CROSS JOIN LATERAL jsonb_array_elements(c.basis->'isics')
            ), basis_links AS (
                SELECT value FROM context c CROSS JOIN LATERAL jsonb_array_elements(c.basis->'links')
            )
            SELECT i.code,i.name,i.scheme,i.encore_rows,i.energy_mode,
                   coalesce(p.isics,'[]'::jsonb)::text AS pressure_isics,
                   coalesce(v.candidates,'[]'::jsonb)::text AS candidates,
                   c.mapping_id,c.label,c.file_sha256,c.sources::text AS sources
            FROM industry i CROSS JOIN context c
            LEFT JOIN LATERAL (
                SELECT jsonb_agg(jsonb_build_object('code',code,
                    'name',coalesce(nullif(btrim(name_ko),''),nullif(btrim(name_en),''),code),
                    'name_ko',name_ko,'name_en',name_en) ORDER BY code) AS isics
                FROM (
                    SELECT l.value->>'isic_code' AS code,n.value->>'name_ko' AS name_ko,n.value->>'name_en' AS name_en
                    FROM basis_links l LEFT JOIN basis_names n ON n.value->>'code'=l.value->>'isic_code'
                    WHERE i.scheme='KSIC11' AND l.value->>'industry_code'=i.code
                    UNION ALL
                    SELECT s.code,s.name_ko,s.name_en
                    FROM industry_isic l JOIN isic s ON s.code=l.isic_code
                    WHERE l.industry_code=i.code AND s.revision=4
                      AND (i.scheme<>'KSIC11' OR (c.basis IS NULL AND c.mapping_id IS NULL))
                ) pressure_rows
            ) p ON true
            LEFT JOIN LATERAL (
                SELECT jsonb_agg(jsonb_build_object('code',s.code,
                    'title',coalesce(nullif(btrim(s.name_en),''),nullif(btrim(s.name_ko),''),s.code))
                    ORDER BY s.code) AS candidates
                FROM industry_isic l JOIN isic s ON s.code=l.isic_code
                WHERE l.industry_code=i.code AND s.revision=5
            ) v ON true
            WHERE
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

    /** 한 SQL 안에서 업종·근거·후보·출처를 읽는다. */
    private Optional<IndustryMatch> findOne(String condition, String code) {
        return db.query(SINGLE_CLASSIFICATION + condition, this::toMatch, code).stream().findFirst();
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
