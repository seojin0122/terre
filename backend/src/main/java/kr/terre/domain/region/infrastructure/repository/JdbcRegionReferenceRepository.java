package kr.terre.domain.region.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import kr.terre.domain.region.model.RegionHierarchy;
import kr.terre.domain.region.model.RegionReferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcRegionReferenceRepository implements RegionReferenceRepository {
    private static final String SELECT = """
            SELECT e.code region_code,e.full_name region_name,
                   s.code sido_code,s.name sido_name,g.code sgg_code,g.name sgg_name
            FROM admin_region e
            LEFT JOIN admin_region g ON g.code=e.parent_code AND g.level='SGG'
            LEFT JOIN admin_region s ON s.code=g.parent_code AND s.level='SIDO'
            WHERE e.level='EMD'
            """;
    private final JdbcTemplate db;

    @Override
    public Optional<RegionHierarchy> locate(double lat, double lng) {
        // 경계선 위나 겹친 경계에서도 같은 행정동을 선택하도록 코드 순서를 고정한다.
        return db.query(SELECT + """
                AND ST_Intersects(e.geom,ST_SetSRID(ST_MakePoint(?,?),4326))
                ORDER BY e.code LIMIT 1
                """, this::row, lng, lat).stream().findFirst();
    }

    @Override
    public List<RegionHierarchy> hierarchies(List<String> codes) {
        return db.query(SELECT + " AND e.code=ANY(string_to_array(?,',')) ORDER BY e.code",
                this::row, String.join(",", codes));
    }

    private RegionHierarchy row(ResultSet rs, int index) throws SQLException {
        return new RegionHierarchy(rs.getString("region_code"), rs.getString("region_name"),
                rs.getString("sido_code"), rs.getString("sido_name"), rs.getString("sgg_code"), rs.getString("sgg_name"));
    }
}
