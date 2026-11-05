package kr.terre.domain.disclosure.infrastructure.repository;

import java.util.List;
import kr.terre.domain.disclosure.model.IndicatorCrosswalkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class JdbcIndicatorCrosswalkRepository implements IndicatorCrosswalkRepository {
    private final JdbcTemplate jdbc;

    @Override public List<Definition> findActive() {
        return jdbc.query("""
                SELECT id, framework_code, code, name, disclosure_code AS disclosure,
                       evidence_rule, input_type, site_scoped, crosswalk_tnfd, crosswalk_esrs
                FROM indicator WHERE active ORDER BY framework_code, sort, id
                """, (rs, n) -> new Definition(rs.getLong("id"), rs.getString("framework_code"),
                rs.getString("code"), rs.getString("name"), rs.getString("disclosure"),
                rs.getString("evidence_rule"), rs.getString("input_type"), rs.getBoolean("site_scoped"),
                blank(rs.getString("crosswalk_tnfd")), blank(rs.getString("crosswalk_esrs"))));
    }
    private static String blank(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}
