package kr.terre.domain.site.infrastructure.repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.site.model.AreaLayerSummary;
import kr.terre.domain.site.model.AreaHit;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteNearbySpatialRepository;
import kr.terre.domain.site.model.SiteProtectedAreaCandidate;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 보호지역 공간 조회 포트의 JDBC(데이터베이스 쿼리) 어댑터다. */
@Repository
@RequiredArgsConstructor
public class JdbcSiteNearbySpatialRepository implements SiteNearbySpatialRepository {

    private static final String CANDIDATES_AND_OVERLAPS = """
            with selected_site as (
                select geom, boundary
                from site
                where id = ? and org_id = ? and deleted_at is null
            ), candidates as (
                select p.id, p.kind, k.name as kind_name, p.name, k.sensitive_area, p.source,
                       s.geom as site_geom, p.geom as area_geom,
                       ST_Distance(s.geom::geography, p.geom::geography) as point_distance_m,
                       ST_Intersects(s.geom, p.geom) as point_inside,
                       coalesce(ST_Intersects(s.boundary, p.geom), false) as boundary_intersects
                from selected_site s
                join active_protected_area p on
                     ST_DWithin(s.geom::geography, p.geom::geography, ?)
                     or (s.boundary is not null and ST_Intersects(s.boundary, p.geom))
                join protected_kind k on k.code = p.kind
            )
            select c.id, c.kind, c.kind_name, c.name, c.sensitive_area, c.source,
                   c.point_distance_m, c.point_inside, c.boundary_intersects, r.radius_m,
                   ST_Area(ST_Intersection(
                       ST_Buffer(c.site_geom::geography, r.radius_m)::geometry, c.area_geom
                   )::geography) as overlap_m2
            from candidates c
            cross join unnest(?::integer[]) as r(radius_m)
            order by c.point_distance_m, c.id, r.radius_m
            """;

    private static final String AREA_LAYER_SUMMARY = """
            with selected_site as (
                select geom
                from site
                where id = ? and org_id = ? and deleted_at is null
            ), available as (
                select exists (
                           select 1 from active_protected_area where kind <> ?
                       ) as protected_layer,
                       exists (
                           select 1 from active_protected_area p
                           join protected_kind k on k.code = p.kind
                           where p.kind <> ? and k.sensitive_area
                       ) as sensitive_layer
            )
            select r.radius_m, a.protected_layer, a.sensitive_layer,
                   coalesce((
                       select ST_Area(ST_UnaryUnion(ST_Collect(
                           ST_CollectionExtract(ST_Intersection(p.geom, circle.geom), 3)
                       ))::geography)
                       from active_protected_area p
                       where p.kind <> ? and ST_Intersects(p.geom, circle.geom)
                   ), 0) as union_m2
            from selected_site s
            cross join unnest(?::integer[]) as r(radius_m)
            cross join available a
            cross join lateral (
                select ST_Buffer(s.geom::geography, r.radius_m)::geometry as geom
            ) circle
            order by r.radius_m
            """;

    private record AreaLayerRow(int radiusM, boolean protectedLayer, boolean sensitiveLayer, double unionM2) {
    }

    private final JdbcTemplate db;

    @Override
    public List<AreaHit> protectedAreas(Site site, List<Integer> radiiM) {
        // 1) 설정 반경 중 최대값으로 대표점에서 찾을 보호지역 후보 범위를 정한다.
        int maxRadiusM = radiiM.stream().mapToInt(Integer::intValue).max().orElseThrow();
        // 2) 정수 반경을 PostgreSQL 배열 값으로 만들고 SQL의 물음표에 묶어 전달한다.
        String radiusArray = "{" + String.join(",", radiiM.stream().map(String::valueOf).toList()) + "}";
        // 3) 한 SQL 결과의 보호지역 번호별로 반경별 면적을 모은다.
        Map<Long, AreaHit> hits = new LinkedHashMap<>();
        // 4) 같은 DB 시점에서 후보와 모든 반경의 면적을 읽어 공개 상태 변경 사이의 불일치를 막는다.
        db.query(CANDIDATES_AND_OVERLAPS, rs -> {
            // 5) 현재 행의 공개 보호지역 번호와 반경을 읽는다.
            long areaId = rs.getLong("id");
            int radiusM = rs.getInt("radius_m");
            // 6) 앞선 반경 행이 있으면 이미 모은 공개 정보와 면적을 재사용한다.
            AreaHit previous = hits.get(areaId);
            // 7) 처음 나온 보호지역은 대표점 거리와 부지 교차를 구분해 후보로 만든다.
            SiteProtectedAreaCandidate candidate = previous == null
                    ? new SiteProtectedAreaCandidate(areaId, rs.getString("kind"), rs.getDouble("point_distance_m"),
                            rs.getBoolean("point_inside"), rs.getBoolean("boundary_intersects"))
                    : previous.candidate();
            // 8) 이전 반경 면적을 복사하고 현재 원과 보호지역의 실제 교차 면적을 추가한다.
            Map<Integer, Double> overlaps = previous == null
                    ? new LinkedHashMap<>() : new LinkedHashMap<>(previous.overlapM2());
            overlaps.put(radiusM, rs.getDouble("overlap_m2"));
            // 9) 한 보호지역의 공개 메타데이터와 반경별 면적을 결과에 갱신한다.
            hits.put(areaId, new AreaHit(candidate,
                    previous == null ? rs.getString("kind_name") : previous.kindName(),
                    previous == null ? rs.getString("name") : previous.name(),
                    previous == null ? rs.getBoolean("sensitive_area") : previous.sensitiveArea(),
                    previous == null ? rs.getString("source") : previous.source(), Map.copyOf(overlaps)));
        }, site.id(), site.orgId(), maxRadiusM, radiusArray);
        // 10) 대표점 반경 또는 부지 교차로 찾은 공개 보호지역만 거리순으로 돌려준다.
        return List.copyOf(hits.values());
    }

    @Override
    public AreaLayerSummary areaLayerSummary(Site site, List<Integer> radiiM) {
        // 1) 검증된 정수 반경 목록을 PostgreSQL 배열 값으로 만들고 물음표에 묶어 전달한다.
        String radiusArray = "{" + String.join(",", radiiM.stream().map(String::valueOf).toList()) + "}";
        // 2) 사업장 소유 범위에서 공개 지정 자료 유무와 원별 합집합 면적을 같은 SQL로 조회한다.
        List<AreaLayerRow> rows = db.query(AREA_LAYER_SUMMARY,
                (rs, rowNum) -> new AreaLayerRow(rs.getInt("radius_m"), rs.getBoolean("protected_layer"),
                        rs.getBoolean("sensitive_layer"), rs.getDouble("union_m2")),
                site.id(), site.orgId(), "NATIONAL_PARK_3KM", "NATIONAL_PARK_3KM",
                "NATIONAL_PARK_3KM", radiusArray);
        // 3) 사업장이 조회 도중 삭제되면 빈 요약을 정상 자료처럼 돌려주지 않는다.
        if (rows.isEmpty()) {
            // 4) 소유 범위 안에 사업장이 없다는 사실을 상위 계층이 다룰 수 있게 알린다.
            throw new IllegalStateException("조회 가능한 사업장이 없습니다.");
        }
        // 5) 반경별 중복 제거된 면적을 응답용 맵에 담는다.
        Map<Integer, Double> unionM2 = new LinkedHashMap<>();
        // 6) 각 원의 면적은 같은 지정이 겹쳐도 합집합으로 계산된 값이다.
        for (AreaLayerRow row : rows) {
            // 7) 자료가 있어도 반경 안에 지정이 없으면 해당 원의 면적은 0이다.
            unionM2.put(row.radiusM(), row.unionM2());
        }
        // 8) 공개 자료 유무는 반경의 0건 결과와 구분해서 돌려준다.
        return new AreaLayerSummary(rows.get(0).protectedLayer(), rows.get(0).sensitiveLayer(),
                Map.copyOf(unionM2));
    }
}
