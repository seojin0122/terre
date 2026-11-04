package kr.terre.domain.reference.infrastructure.repository;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import kr.terre.domain.reference.model.ActivityRecommendationCatalogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class JdbcActivityRecommendationCatalogRepository implements ActivityRecommendationCatalogRepository {
    private final JdbcTemplate jdbc;

    @Override
    public List<Entry> find(long versionId) {
        return jdbc.query("""
                SELECT ia.activity_code, ia.issue_code, a.name, a.group_name, a.mitigation_step,
                       a.difficulty, a.expected_effect, a.ecosystem, a.description, a.exec_available, ia.fit_score
                FROM issue_activity ia JOIN activity_type a ON a.code=ia.activity_code
                WHERE ia.version_id=? ORDER BY ia.issue_code, ia.activity_code
                """, (rs, n) -> new Entry(rs.getString("activity_code"), rs.getString("issue_code"), rs.getString("name"),
                rs.getString("group_name"), rs.getString("mitigation_step"), rs.getString("difficulty"),
                rs.getString("expected_effect"), rs.getString("ecosystem"), rs.getString("description"),
                rs.getString("exec_available"), rs.getBigDecimal("fit_score")), versionId);
    }

    @Override
    public Map<String, String> groupNames() {
        Map<String, String> names = new LinkedHashMap<>();
        jdbc.query("SELECT code,name FROM priority_group ORDER BY sort,code", rs -> { names.put(rs.getString(1), rs.getString(2)); });
        return names;
    }
}
