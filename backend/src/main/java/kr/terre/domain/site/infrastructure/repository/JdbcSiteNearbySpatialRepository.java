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

    // 반경별 요약도 같은 방식으로 나눈다. 1단계는 위 FIND_CANDIDATE_IDS 를 그대로 다시 쓴다.
    //
    //   1단계 FIND_CANDIDATE_IDS    어느 보호지역을 볼지 (위와 공용)
    //   2단계 CHECK_LAYER_AVAILABILITY  자료 자체가 있기는 한가 (반경과 무관)
    //   3단계 READ_UNION_AREA       반경마다 합쳐서 얼마나 넓은가

    /**
     * 자료 유무 두 가지. 반경과 상관없는 값이라 따로 한 번만 읽는다.
     *
     * <p>이게 있어야 "반경 안에 지정이 0건"과 "애초에 자료가 없음"을 구분할 수 있다.
     */
    private static final String CHECK_LAYER_AVAILABILITY = """
            select exists (
                       select 1 from active_protected_area where kind <> ?
                   ) as protected_layer,
                   exists (
                       select 1 from active_protected_area p
                       join protected_kind k on k.code = p.kind
                       where k.sensitive_area
                   ) as sensitive_layer
            """;

    /**
     * 반경마다 원을 그려, 그 안에 걸친 보호지역을 하나로 합친 넓이를 잰다.
     *
     * <p>같은 곳이 여러 제도로 중복 지정돼 있어도 {@code ST_UnaryUnion} 으로 한 번만 센다.
     * 국립공원 3km 완충({@code kind <> ?})은 국립공원과 겹쳐 두 번 세어지므로 뺀다.
     *
     * <p>대상을 1단계가 고른 후보로 좁힌다. 어떤 반경의 원에 걸치려면 최대 반경 안에 있어야 하므로
     * 후보 집합은 항상 이들을 포함한다 — 결과는 같고, {@code protectedAreas()} 와 같은 보호지역을
     * 보게 되는 이점이 따라온다.
     *
     * <p>후보가 없어도 {@code left join} 이라 반경마다 0 이 한 행씩 나온다. 행이 아예 없으면
     * 조회 도중 사업장이 지워졌다는 뜻이다.
     */
    private static final String READ_UNION_AREA = """
            select r.radius_m,
                   coalesce(ST_Area(ST_UnaryUnion(ST_Collect(
                       ST_CollectionExtract(ST_Intersection(p.geom, circle.geom), 3)
                   ))::geography), 0) as union_m2
            from site s
            cross join unnest(?::integer[]) as r(radius_m)
            cross join lateral (
                select ST_Buffer(s.geom::geography, r.radius_m, 'quad_segs=32')::geometry as geom
            ) circle
            left join active_protected_area p
              on p.id = any(?::bigint[]) and p.kind <> ? and ST_Intersects(p.geom, circle.geom)
            where s.id = ? and s.deleted_at is null
            group by r.radius_m
            order by r.radius_m
            """;

    /** 국립공원 3km 완충 구역. 국립공원 본체와 겹쳐 두 번 세어지므로 합집합 면적에서 뺀다. */
    private static final String BUFFER_KIND = "NATIONAL_PARK_3KM";

    /** 자료 유무 두 가지를 담는다. */
    private record LayerAvailability(boolean protectedLayer, boolean sensitiveLayer) {
    }

    private final JdbcTemplate db;

    @Override
    public List<AreaHit> protectedAreas(Site site, List<Integer> radiiM) {
        // 1) 1단계 — 어느 보호지역을 볼지 번호만 먼저 고른다. 보통 한 자릿수로 줄어든다.
        List<Long> candidateIds = findCandidateIds(site.id(), radiiM, 1.0);
        // 2) 후보가 없으면 남은 두 번의 조회를 할 이유가 없다.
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

    @Override
    public AreaLayerSummary areaLayerSummary(Site site, List<Integer> radiiM) {
        // 1) 2단계 — 자료 유무 두 가지. 반경과 무관해서 한 번만 읽는다.
        LayerAvailability availability = db.queryForObject(CHECK_LAYER_AVAILABILITY,
                (rs, rowNum) -> new LayerAvailability(
                        rs.getBoolean("protected_layer"), rs.getBoolean("sensitive_layer")),
                BUFFER_KIND);

        // 2) 1단계 — protectedAreas() 와 같은 쿼리로 후보를 고른다. 두 조회가 같은 보호지역을 본다.
        //    후보가 비어도 아래 조회를 그대로 돌린다 — 사업장이 지워진 경우(행 0개)와
        //    걸친 지정이 없는 경우(면적 0)를 구분해야 하기 때문이다.
        List<Long> candidateIds = findCandidateIds(site.id(), radiiM, UNION_SEARCH_MARGIN);

        // 3) 3단계 — 반경별로 중복을 제거한 합집합 면적을 읽는다.
        Map<Integer, Double> unionM2 = new LinkedHashMap<>();
        db.query(READ_UNION_AREA, rs -> {
            unionM2.put(rs.getInt("radius_m"), rs.getDouble("union_m2"));
        }, toSqlArray(radiiM), toSqlArray(candidateIds), BUFFER_KIND, site.id());

        // 4) 사업장이 조회 도중 삭제되면 빈 요약을 정상 자료처럼 돌려주지 않는다.
        if (unionM2.isEmpty()) {
            throw new IllegalStateException("조회 가능한 사업장이 없습니다.");
        }
        // 5) 자료 유무는 "반경 안에 0건"과 구분해서 함께 돌려준다.
        return new AreaLayerSummary(availability.protectedLayer(), availability.sensitiveLayer(),
                Map.copyOf(unionM2));
    }

    /**
     * 합집합 면적을 구할 때 후보를 찾는 반경에 주는 여유.
     *
     * <p>면적을 재는 원은 {@code ST_Buffer(geography, r)} 인데, 이건 {@code _ST_BestSRID} 로 투영한 뒤
     * 그리므로 축척 왜곡(0.1% 안팎)이 있다. 그래서 거리가 딱 최대 반경 언저리인 보호지역이 원에는 닿는데
     * {@code ST_DWithin(최대 반경)} 에서는 빠질 수 있다. 1% 넓게 잡아 그런 경우까지 후보에 넣는다.
     * 넓게 잡아도 면적은 원과의 교차로만 계산하므로 결과는 달라지지 않는다.
     *
     * <p>{@link #protectedAreas} 는 이 여유를 쓰지 않는다. 거기서 넓히면 반경 밖 보호지역이
     * 목록에 그대로 나가기 때문이다.
     */
    private static final double UNION_SEARCH_MARGIN = 1.01;

    /**
     * 1단계 조회. 두 공개 메서드가 같은 방식으로 후보를 고르도록 한곳에 둔다.
     *
     * @param siteId 사업장 번호
     * @param radiiM 설정 반경 전체. 그중 최대값이 후보를 찾을 범위가 된다.
     * @param margin 그 최대값에 곱할 여유. 목록을 돌려줄 때는 1.0(정확히), 면적을 잴 때는
     *               {@link #UNION_SEARCH_MARGIN}
     */
    private List<Long> findCandidateIds(long siteId, List<Integer> radiiM, double margin) {
        int maxRadiusM = radiiM.stream().mapToInt(Integer::intValue).max().orElseThrow();
        double searchRadiusM = maxRadiusM * margin;
        return db.queryForList(FIND_CANDIDATE_IDS, Long.class, siteId, searchRadiusM, searchRadiusM);
    }

    /** 숫자 목록을 PostgreSQL 배열 리터럴({@code {1,2,3}})로 바꾼다. 빈 목록은 {@code {}} 가 된다. */
    private static String toSqlArray(List<? extends Number> values) {
        return "{" + String.join(",", values.stream().map(String::valueOf).toList()) + "}";
    }
}
