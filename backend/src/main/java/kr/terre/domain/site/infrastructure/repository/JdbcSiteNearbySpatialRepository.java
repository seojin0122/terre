package kr.terre.domain.site.infrastructure.repository;

import java.util.ArrayList;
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

    // 보호지역 조회는 세 걸음으로 나눠 한다. 한 SQL 로 묶으면 빠르지만 읽기가 어렵고,
    // nearby() 전체가 하나의 REPEATABLE_READ 트랜잭션이라 세 번 나눠 읽어도 같은 시점의 자료를 본다.
    //
    //   1단계 FIND_CANDIDATE_IDS  "어느 보호지역을 볼지"   → 번호 목록 (보통 한 자릿수)
    //   2단계 READ_OVERLAPS       "반경별로 얼마나 겹치나" → 번호 × 반경 → 면적
    //   3단계 READ_CANDIDATES     "그게 뭐고 얼마나 먼가"  → 이름 · 종류 · 거리 (거리순)

    /**
     * 1단계. 반경 안에 있거나 부지 영역과 겹치는 보호지역의 <b>번호만</b> 고른다.
     *
     * <p>공간 인덱스는 {@code idx_protected_area_geom = GIST(geom)}, 즉 <b>geometry</b> 타입에 걸려 있다.
     * 인덱스가 걸린 칼럼을 {@code p.geom::geography} 로 캐스팅하면 타입이 달라져 인덱스를 못 쓰고
     * 보호지역 2만 건을 전부 훑는다. 그래서 geometry 끼리 비교하는 {@code ST_Intersects} 로 먼저 좁히고,
     * 정확한 거리는 그 뒤의 {@code ST_DWithin} 이 맡는다.
     *
     * <p>검색 원은 32각형이라 참 측지원보다 살짝 안쪽이다. 그래서 반경에 2% 여유를 준다 —
     * 넓게 잡아도 {@code ST_DWithin} 이 정확히 잘라내므로 결과는 달라지지 않는다.
     *
     * <p>두 조건을 {@code or} 로 묶으면 양쪽 다 인덱스를 못 타므로 {@code union} 으로 나눈다.
     */
    private static final String FIND_CANDIDATE_IDS = """
            with target as materialized (
                select geom, boundary from site where id = ? and deleted_at is null
            )
            select p.id
            from target t
            join active_protected_area p
              on ST_Intersects(p.geom, ST_Buffer(t.geom::geography, ? * 1.02, 'quad_segs=8')::geometry)
            where ST_DWithin(t.geom::geography, p.geom::geography, ?)
            union
            select p.id
            from target t
            join active_protected_area p on ST_Intersects(t.boundary, p.geom)
            where t.boundary is not null
            """;

    /** 2단계. 1단계가 고른 번호에 대해, 반경마다 원을 그려 겹친 넓이를 잰다. 번호 × 반경 만큼 행이 나온다. */
    private static final String READ_OVERLAPS = """
            select p.id, r.radius_m,
                   ST_Area(ST_Intersection(
                       ST_Buffer(s.geom::geography, r.radius_m, 'quad_segs=32')::geometry, p.geom
                   )::geography) as overlap_m2
            from site s
            join active_protected_area p on p.id = any(?::bigint[])
            cross join unnest(?::integer[]) as r(radius_m)
            where s.id = ? and s.deleted_at is null
            """;

    /** 3단계. 1단계가 고른 번호의 표시 정보와 대표점 거리를 가까운 순으로 읽는다. */
    private static final String READ_CANDIDATES = """
            select p.id, p.kind, k.name as kind_name, p.name, k.sensitive_area, p.source,
                   ST_Distance(s.geom::geography, p.geom::geography) as point_distance_m,
                   ST_Intersects(s.geom, p.geom) as point_inside,
                   coalesce(ST_Intersects(s.boundary, p.geom), false) as boundary_intersects
            from site s
            join active_protected_area p on p.id = any(?::bigint[])
            join protected_kind k on k.code = p.kind
            where s.id = ? and s.deleted_at is null
            order by point_distance_m, p.id
            """;

    private static final String AREA_LAYER_SUMMARY = """
            with selected_site as (
                select geom
                from site
                where id = ? and deleted_at is null
            ), available as (
                select exists (
                           select 1 from active_protected_area where kind <> ?
                       ) as protected_layer,
                       exists (
                           select 1 from active_protected_area p
                           join protected_kind k on k.code = p.kind
                           where k.sensitive_area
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
                select ST_Buffer(s.geom::geography, r.radius_m, 'quad_segs=32')::geometry as geom
            ) circle
            order by r.radius_m
            """;

    private record AreaLayerRow(int radiusM, boolean protectedLayer, boolean sensitiveLayer, double unionM2) {
    }

    private final JdbcTemplate db;

    @Override
    public List<AreaHit> protectedAreas(Site site, List<Integer> radiiM) {
        // 1) 설정 반경 중 최대값이 후보를 찾을 범위다.
        int maxRadiusM = radiiM.stream().mapToInt(Integer::intValue).max().orElseThrow();

        // 2) 1단계 — 어느 보호지역을 볼지 번호만 먼저 고른다. 보통 한 자릿수로 줄어든다.
        List<Long> candidateIds = db.queryForList(FIND_CANDIDATE_IDS, Long.class,
                site.id(), maxRadiusM, maxRadiusM);
        // 3) 후보가 없으면 남은 두 번의 조회를 할 이유가 없다.
        if (candidateIds.isEmpty()) {
            return List.of();
        }
        // 4) 고른 번호와 반경을 PostgreSQL 배열 값으로 만들어 남은 두 조회에 함께 넘긴다.
        String idArray = toSqlArray(candidateIds);
        String radiusArray = toSqlArray(radiiM);

        // 5) 2단계 — 반경별로 겹친 면적을 모은다. 보호지역 번호 → (반경 → 면적) 모양이다.
        Map<Long, Map<Integer, Double>> overlapsByArea = new LinkedHashMap<>();
        db.query(READ_OVERLAPS, rs -> {
            overlapsByArea.computeIfAbsent(rs.getLong("id"), key -> new LinkedHashMap<>())
                    .put(rs.getInt("radius_m"), rs.getDouble("overlap_m2"));
        }, idArray, radiusArray, site.id());

        // 6) 3단계 — 표시 정보를 대표점 거리순으로 읽으면서, 5)에서 모은 면적을 붙여 완성한다.
        List<AreaHit> hits = new ArrayList<>();
        db.query(READ_CANDIDATES, rs -> {
            long areaId = rs.getLong("id");
            SiteProtectedAreaCandidate candidate = new SiteProtectedAreaCandidate(areaId, rs.getString("kind"),
                    rs.getDouble("point_distance_m"), rs.getBoolean("point_inside"),
                    rs.getBoolean("boundary_intersects"));
            hits.add(new AreaHit(candidate, rs.getString("kind_name"), rs.getString("name"),
                    rs.getBoolean("sensitive_area"), rs.getString("source"),
                    Map.copyOf(overlapsByArea.getOrDefault(areaId, Map.of()))));
        }, idArray, site.id());
        // 7) 3단계의 order by 가 거리순이라 그 순서 그대로 돌려준다.
        return List.copyOf(hits);
    }

    /** 숫자 목록을 PostgreSQL 배열 리터럴({@code {1,2,3}})로 바꾼다. */
    private static String toSqlArray(List<? extends Number> values) {
        return "{" + String.join(",", values.stream().map(String::valueOf).toList()) + "}";
    }

    @Override
    public AreaLayerSummary areaLayerSummary(Site site, List<Integer> radiiM) {
        // 1) 검증된 정수 반경 목록을 PostgreSQL 배열 값으로 만들고 물음표에 묶어 전달한다.
        String radiusArray = "{" + String.join(",", radiiM.stream().map(String::valueOf).toList()) + "}";
        // 2) 서비스가 접근을 확인한 사업장의 공개 지정 자료 유무와 원별 합집합 면적을 같은 SQL로 조회한다.
        List<AreaLayerRow> rows = db.query(AREA_LAYER_SUMMARY,
                (rs, rowNum) -> new AreaLayerRow(rs.getInt("radius_m"), rs.getBoolean("protected_layer"),
                        rs.getBoolean("sensitive_layer"), rs.getDouble("union_m2")),
                site.id(), "NATIONAL_PARK_3KM", "NATIONAL_PARK_3KM", radiusArray);
        // 3) 사업장이 조회 도중 삭제되면 빈 요약을 정상 자료처럼 돌려주지 않는다.
        if (rows.isEmpty()) {
            // 4) 조회 가능한 사업장이 없다는 사실을 상위 계층이 다룰 수 있게 알린다.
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
