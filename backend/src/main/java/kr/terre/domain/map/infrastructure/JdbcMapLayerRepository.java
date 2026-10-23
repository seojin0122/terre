package kr.terre.domain.map.infrastructure;

import java.util.List;
import kr.terre.domain.map.model.MapLayer;
import kr.terre.domain.map.model.MapLayerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 공개 레이어만 읽고 등록자·파일 정보는 조회하지 않는다. */
@Repository
@RequiredArgsConstructor
public class JdbcMapLayerRepository implements MapLayerRepository {

    private static final String PARK_BUFFER = "NATIONAL_PARK_3KM";
    private static final String VWORLD_KINDS = String.join(",", "NATIONAL_PARK", "PROVINCIAL_PARK", "COUNTY_PARK",
            "WETLAND", "MARINE_PROTECTED", "WILDLIFE_PROTECTION", "FOREST_PROTECTION", "BAEKDUDAEGAN", "WATER_SOURCE");

    private final JdbcTemplate db;

    @Override
    public List<MapLayer> findPublicLayers() {
        return db.query("""
                WITH feature_metadata AS (
                    SELECT kind,
                           string_agg(DISTINCT nullif(btrim(source), ''), ' · '
                                      ORDER BY nullif(btrim(source), '')) AS source,
                           max(source_date)::text AS ref_date
                    FROM active_protected_area GROUP BY kind
                )
                SELECT k.code, k.name, k.color, k.default_on, k.sensitive_area, k.sensitive_type,
                       coalesce(nullif(btrim(k.source), ''),
                                CASE WHEN f.source IS NOT NULL THEN
                                    CASE WHEN nullif(btrim(d.provider), '') IS NULL
                                              OR position(d.provider IN f.source) > 0 THEN f.source
                                         ELSE d.provider || ' · ' || f.source END
                                END,
                                nullif(concat_ws(' · ', d.provider, d.name), '')) AS source,
                       coalesce(k.ref_date::text, f.ref_date, nullif(btrim(d.as_of), '')) AS ref_date
                FROM protected_kind k
                LEFT JOIN feature_metadata f ON f.kind = k.code
                LEFT JOIN data_source d ON d.code = CASE
                    WHEN k.code = ? THEN ?
                    WHEN k.code = ANY(string_to_array(?, ',')) THEN ?
                END
                WHERE k.is_public
                ORDER BY k.sort, k.code
                """, (rs, row) -> new MapLayer(rs.getString("code"), rs.getString("name"), rs.getString("color"),
                rs.getBoolean("default_on"), rs.getBoolean("sensitive_area"), rs.getString("sensitive_type"),
                rs.getString("source"), rs.getString("ref_date")),
                PARK_BUFFER, "NP_BUFFER", VWORLD_KINDS, "PROTECTED_VWORLD");
    }

    @Override
    public String findFeatureRevision() {
        // xmin 은 도형을 같은 개수로 UPDATE 하거나 재적재해도 바뀌므로 큰 좌표 값을 해시할 필요가 없다.
        return db.queryForObject("""
                SELECT md5(coalesce(string_agg(a.id::text || ':' || p.xmin::text, ',' ORDER BY a.id), ''))
                FROM active_protected_area a
                JOIN protected_area p ON p.id = a.id
                """, String.class);
    }
}
