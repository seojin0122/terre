package kr.terre.domain.species.infrastructure.repository;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import kr.terre.domain.species.model.RegionSpecies;
import kr.terre.domain.species.model.RegionSpeciesRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
public class JdbcRegionSpeciesRepository implements RegionSpeciesRepository {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private static final String OBSERVATIONS = """
            WITH region AS (SELECT ST_UnaryUnion(ST_Collect(geom)) geom FROM admin_region
                            WHERE code=ANY(string_to_array(?,','))),
            scoped AS NOT MATERIALIZED (SELECT o.* FROM species_observation o JOIN customer_project p ON p.id=o.project_id
                       WHERE (? OR p.org_id=? OR p.created_by=?)),
            matching AS (SELECT o.* FROM scoped o JOIN species s ON s.ktsn=o.ktsn CROSS JOIN region r
                         WHERE o.geom && r.geom AND ST_Covers(r.geom,o.geom)),
            species_rows AS (
                SELECT s.ktsn,s.korean_name,s.scientific_name,s.taxon_group,s.photo_url,s.photo_credit,s.photo_page,s.source,s.source_fields,
                       min(CASE WHEN o.grade IN ('I','II') THEN o.grade ELSE s.endangered_grade END) grade
                FROM matching o JOIN species s ON s.ktsn=o.ktsn
                WHERE (CASE WHEN o.grade IN ('I','II') THEN o.grade ELSE s.endangered_grade END) IN ('I','II')
                GROUP BY s.ktsn
            )
            """;
    @Override public RegionSpecies.Observations find(List<String> codes, RegionSpecies.Scope scope) {
        Object[] args = {String.join(",",codes),scope.administrator(),scope.orgId(),scope.creatorId()};
        var summary = db.queryForObject(OBSERVATIONS + """
                SELECT EXISTS(SELECT 1 FROM scoped) dataset,EXISTS(SELECT 1 FROM matching) matching,
                       count(*) total,count(*) FILTER(WHERE grade='I') grade1,count(*) FILTER(WHERE grade='II') grade2,
                       (SELECT extract(year from max(observed_on))::integer FROM matching) last_year,
                       string_agg(DISTINCT source,' · ' ORDER BY source) source FROM species_rows
                """,(rs,n)->new RegionSpecies.Observations(rs.getBoolean("dataset"),rs.getBoolean("matching"),rs.getLong("total"),
                rs.getLong("grade1"),rs.getLong("grade2"),(Integer)rs.getObject("last_year"),rs.getString("source"),List.of()),args);
        var cards = db.query(OBSERVATIONS + """
                SELECT * FROM species_rows ORDER BY grade,korean_name,ktsn LIMIT 5
                """,(rs,n)->new RegionSpecies.Card(rs.getString("ktsn"),rs.getString("korean_name"),rs.getString("scientific_name"),
                rs.getString("taxon_group"),rs.getString("grade"),rs.getString("photo_url"),rs.getString("photo_credit"),rs.getString("photo_page"),
                sourceValues(rs.getString("source_fields"))),args);
        return new RegionSpecies.Observations(summary.datasetPresent(),summary.matchingRecords(),summary.total(),summary.grade1(),
                summary.grade2(),summary.lastYear(),summary.source(),cards);
    }
    Map<String,String> sourceValues(String raw) {
        if (raw == null) return Map.of();
        try {
            var payload = json.readTree(raw);
            if (!payload.path("keyVersion").isInt() || payload.path("keyVersion").asInt()!=2) return Map.of();
            var keys = payload.path("fieldKeys"); var values = payload.path("values");
            var allowed = payload.path("displayAllowedKeys");
            if (!keys.isArray() || !values.isArray() || keys.size()!=values.size()) return Map.of();
            if (!allowed.isArray()) return Map.of();
            Set<String> allowedKeys = new HashSet<>();
            for (var key : allowed) {
                if (!key.isString() || !key.asString().matches("source\\.[a-f0-9]{20}") || !allowedKeys.add(key.asString())) return Map.of();
            }
            Set<String> seen = new HashSet<>();
            Map<String,String> result = new LinkedHashMap<>();
            for (int i=0;i<keys.size();i++) {
                if (!keys.get(i).isString()) return Map.of();
                String key=keys.get(i).asString(); var value=values.get(i);
                if (!key.matches("source\\.[a-f0-9]{20}") || !seen.add(key)) return Map.of();
                // 현재 열 목록이 바뀌어도 이전 원본에서 비공개였던 값은 되살리지 않는다.
                if (!allowedKeys.contains(key)) continue;
                if (value.isValueNode() || value.isNull()) result.put(key,value.isNull()?null:value.asString());
            }
            if (!seen.containsAll(allowedKeys)) return Map.of();
            return result;
        } catch (RuntimeException ex) { return Map.of(); }
    }
}
