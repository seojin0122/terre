package kr.terre.domain.site.infrastructure.repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
}
