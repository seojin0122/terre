package kr.terre.domain.species.infrastructure.repository;

import java.util.List;
import kr.terre.domain.species.model.NearbySpeciesRepository;
import kr.terre.domain.species.model.NearbySpeciesSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 기업 소유 관측의 보호종 집계를 PostGIS에서 읽는 어댑터다. */
@Repository
@RequiredArgsConstructor
public class JdbcNearbySpeciesRepository implements NearbySpeciesRepository {

    private static final String SUMMARY = """
            with radii as (
                select unnest(?::integer[]) as radius_m
            ), scoped as not materialized (
                select o.ktsn, o.geom, o.grade
                from species_observation o
                join customer_project p on p.id = o.project_id
                where p.org_id = ?
            ), dataset as (
                select exists(select 1 from scoped) as present
            ), eligible as (
                select o.ktsn, o.geom,
                       case when o.grade in ('I','II') then o.grade else s.endangered_grade end as grade
                from scoped o
                join species s on s.ktsn = o.ktsn
                where o.geom is not null
                  and (case when o.grade in ('I','II') then o.grade else s.endangered_grade end) in ('I','II')
            ), matched as (
                select r.radius_m, e.ktsn, min(e.grade) as grade
                from radii r
                join eligible e on ST_DWithin(
                    ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography,
                    e.geom::geography, r.radius_m
                )
                group by r.radius_m, e.ktsn
            )
            select r.radius_m, d.present as dataset_present,
                   count(m.ktsn) as total,
                   count(m.ktsn) filter (where m.grade = 'I') as grade1,
                   count(m.ktsn) filter (where m.grade = 'II') as grade2
            from radii r
            cross join dataset d
            left join matched m on m.radius_m = r.radius_m
            group by r.radius_m, d.present
            order by r.radius_m
            """;

    private record SummaryRow(int radiusM, boolean datasetPresent, long total, long grade1, long grade2) {
    }

    private final JdbcTemplate db;

    @Override
    public NearbySpeciesSummary summarize(long orgId, double lat, double lng, List<Integer> radiiM) {
        // 1) 반경이 없으면 자료 유무를 잘못 해석하지 않도록 조회를 거절한다.
        if (radiiM == null || radiiM.isEmpty()) {
            // 2) 공개 가능한 반경을 하나 이상 지정해야 고유종 수를 계산할 수 있다.
            throw new IllegalArgumentException("보호종 집계 반경이 없습니다.");
        }
        // 3) 정수 반경을 PostgreSQL 배열 값으로 만들어 SQL 물음표에 묶어 전달한다.
        String radiusArray = "{" + String.join(",", radiiM.stream().map(String::valueOf).toList()) + "}";
        // 4) 소유 기업 관측과 대표점 좌표만 사용해 반경별 고유종 수를 DB에서 받는다.
        List<SummaryRow> rows = db.query(SUMMARY,
                (rs, rowNum) -> new SummaryRow(rs.getInt("radius_m"), rs.getBoolean("dataset_present"),
                        rs.getLong("total"), rs.getLong("grade1"), rs.getLong("grade2")),
                radiusArray, orgId, lng, lat);
        // 5) 각 반경의 고유 보호종 수만 응답으로 옮기며 관측 좌표와 기록 번호는 버린다.
        List<NearbySpeciesSummary.Count> counts = rows.stream()
                .map(row -> new NearbySpeciesSummary.Count(row.radiusM(), row.total(), row.grade1(), row.grade2()))
                .toList();
        // 6) 자료 자체가 없는 상태와 자료는 있으나 반경 안 결과가 0인 상태를 분리한다.
        return new NearbySpeciesSummary(rows.get(0).datasetPresent(), counts);
    }
}
