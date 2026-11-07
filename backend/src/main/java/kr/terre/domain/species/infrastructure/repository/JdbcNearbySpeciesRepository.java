package kr.terre.domain.species.infrastructure.repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.species.model.NearbySpeciesRepository;
import kr.terre.domain.species.model.NearbySpeciesSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 전체 프로젝트 관측의 보호종 집계를 PostGIS에서 읽는 어댑터다. */
@Repository
@RequiredArgsConstructor
public class JdbcNearbySpeciesRepository implements NearbySpeciesRepository {

    // 조회를 두 걸음으로 나눈다. 세는 일은 Java 가 맡는다.
    //
    //   1단계 CHECK_DATASET_PRESENT  관측 자료가 있기는 한가 (반경과 무관)
    //   2단계 FIND_SPECIES_IN_RADII  반경마다 어떤 종이 걸리나 (반경 × 종 한 줄씩)

    /**
     * 관측 자료 자체가 있는지. 반경과 무관해서 한 번만 읽는다.
     *
     * <p>이게 있어야 "반경 안에 0종"과 "애초에 자료가 없음"을 구분할 수 있다.
     * 종 목록에 없는 관측과 좌표 없는 관측은 세지 않는다.
     */
    private static final String CHECK_DATASET_PRESENT = """
            select exists (
                       select 1 from species_observation o
                       join species s on s.ktsn = o.ktsn
                       where o.geom is not null
                   ) as present
            """;

    /**
     * 반경마다 그 안에 기록이 있는 멸종위기 I·II 등급 종을 한 줄씩 돌려준다.
     *
     * <p>{@code distinct} 는 SQL 에 남겨 둔다. 같은 종이 수십 번 관측됐을 수 있어서,
     * 여기서 줄이지 않으면 관측 기록을 전부 Java 로 가져오게 된다.
     * 반면 등급별로 세는 일은 넘어온 줄만 보면 되므로 {@link #summarize} 에서 한다.
     *
     * <p>공간 인덱스는 {@code idx_species_observation_geom = GIST(geom)}, 즉 <b>geometry</b> 에 걸려 있다.
     * {@code o.geom::geography} 로 인덱스 칼럼을 캐스팅하면 타입이 달라져 인덱스를 못 쓰고 관측을 전부
     * 훑는다. 그래서 가장 큰 반경으로 만든 검색 원과 geometry 끼리 비교해 1차로 좁히고, 반경별 정확한
     * 거리는 그 뒤의 {@code ST_DWithin} 이 맡는다. 검색 원은 32각형이라 참 측지원보다 안쪽이므로
     * 반경에 2% 여유를 둔다 — 넓게 잡아도 {@code ST_DWithin} 이 정확히 잘라낸다.
     */
    private static final String FIND_SPECIES_IN_RADII = """
            with target as materialized (
                select ST_SetSRID(ST_MakePoint(?, ?), 4326) as geom
            ), search_area as materialized (
                select ST_Buffer(t.geom::geography, ? * 1.02, 'quad_segs=8')::geometry as circle
                from target t
            )
            select distinct r.radius_m, o.ktsn, s.endangered_grade as grade
            from unnest(?::integer[]) as r(radius_m)
            cross join target t
            cross join search_area a
            join species_observation o
              on ST_Intersects(o.geom, a.circle)
             and ST_DWithin(t.geom::geography, o.geom::geography, r.radius_m)
            join species s on s.ktsn = o.ktsn
            where o.geom is not null
              and s.endangered_grade in ('I','II')
            """;

    private final JdbcTemplate db;

    @Override
    public NearbySpeciesSummary summarize(double lat, double lng, List<Integer> radiiM) {
        // 1) 반경이 없으면 자료 유무를 잘못 해석하지 않도록 조회를 거절한다.
        if (radiiM == null || radiiM.isEmpty()) {
            // 2) 공개 가능한 반경을 하나 이상 지정해야 고유종 수를 계산할 수 있다.
            throw new IllegalArgumentException("보호종 집계 반경이 없습니다.");
        }
        // 3) 1단계 — 자료 유무를 먼저 읽는다. 반경과 무관해서 한 번이면 된다.
        boolean datasetPresent = Boolean.TRUE.equals(
                db.queryForObject(CHECK_DATASET_PRESENT, Boolean.class));

        // 4) 반경 목록을 작은 순서로 중복 없이 정리한다. 응답도 이 순서를 따른다.
        List<Integer> orderedRadii = radiiM.stream().distinct().sorted().toList();
        String radiusArray = "{" + String.join(",", orderedRadii.stream().map(String::valueOf).toList()) + "}";

        // 5) 2단계 — 반경별로 걸린 종을 한 줄씩 받아 등급만 모은다. 반경 → 등급 목록.
        //    가장 큰 반경이 1차로 후보를 좁히는 검색 원의 크기가 된다.
        int maxRadiusM = orderedRadii.get(orderedRadii.size() - 1);
        Map<Integer, List<String>> gradesByRadius = new LinkedHashMap<>();
        orderedRadii.forEach(radiusM -> gradesByRadius.put(radiusM, new ArrayList<>()));
        db.query(FIND_SPECIES_IN_RADII, rs -> {
            gradesByRadius.get(rs.getInt("radius_m")).add(rs.getString("grade"));
        }, lng, lat, maxRadiusM, radiusArray);

        // 6) 등급별로 센다. 한 줄이 고유종 하나라서 줄 수가 곧 고유종 수다.
        //    (SQL 의 count(...) filter (where grade = ...) 를 대신한다)
        List<NearbySpeciesSummary.Count> counts = orderedRadii.stream()
                .map(radiusM -> {
                    List<String> grades = gradesByRadius.get(radiusM);
                    long grade1 = grades.stream().filter("I"::equals).count();
                    long grade2 = grades.stream().filter("II"::equals).count();
                    return new NearbySpeciesSummary.Count(radiusM, grades.size(), grade1, grade2);
                })
                .toList();
        // 7) 자료 자체가 없는 상태와 자료는 있으나 반경 안 결과가 0인 상태를 분리한다.
        return new NearbySpeciesSummary(datasetPresent, counts);
    }
}
