package kr.terre.domain.project.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import kr.terre.domain.project.infrastructure.entity.CustomerProjectEntity;
import kr.terre.domain.project.model.Project;
import kr.terre.domain.project.model.ProjectCustomer;
import kr.terre.domain.project.model.ProjectRepository;
import kr.terre.domain.project.model.StartMonth;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class ProjectRepositoryAdapter implements ProjectRepository {
    private static final String PROJECT_SELECT = """
            SELECT p.id, p.org_id, o.name AS org_name, p.region_code, r.full_name AS region_name, p.start_month,
                   to_char(x.last_observed_on, 'YYYY-MM') AS last_record_month, coalesce(x.records, 0) AS records
            FROM customer_project p
            JOIN organization o ON o.id = p.org_id
            JOIN admin_region r ON r.code = p.region_code
            LEFT JOIN LATERAL (
                SELECT max(observed_on) AS last_observed_on, count(*) AS records
                FROM species_observation WHERE project_id = p.id
            ) x ON true
            """;

    private final JdbcTemplate jdbc;
    private final CustomerProjectJpaRepository entities;

    @Override
    public Optional<Project> find(long projectId) {
        return jdbc.query(PROJECT_SELECT + " WHERE p.id = ?", ProjectRepositoryAdapter::project, projectId).stream().findFirst();
    }

    @Override
    public List<Project> findActiveProjects() {
        return jdbc.query(PROJECT_SELECT + " WHERE o.contract_status = 'ACTIVE' ORDER BY p.created_at DESC, p.id DESC",
                ProjectRepositoryAdapter::project);
    }

    @Override
    public List<ProjectCustomer> findActiveCustomers() {
        return jdbc.query("""
                SELECT o.id, o.name FROM organization o
                WHERE o.contract_status = 'ACTIVE'
                  AND EXISTS (SELECT 1 FROM member m WHERE m.org_id = o.id AND m.role = 'CORP')
                ORDER BY o.name, o.id
                """, (rs, row) -> new ProjectCustomer(rs.getLong("id"), rs.getString("name")));
    }

    @Override
    public boolean lockActiveCustomer(long orgId) {
        // 생성이 끝날 때까지 계약 상태 변경·기업 삭제와 엇갈리지 않게 한다.
        return !jdbc.queryForList("SELECT id FROM organization WHERE id = ? AND contract_status = 'ACTIVE' FOR SHARE",
                Long.class, orgId).isEmpty();
    }

    @Override
    public boolean isEmd(String code) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM admin_region WHERE code = ? AND level = 'EMD')", Boolean.class, code));
    }

    @Override
    public Project create(long orgId, String regionCode, StartMonth startMonth, long createdBy) {
        var saved = entities.saveAndFlush(CustomerProjectEntity.builder().orgId(orgId).regionCode(regionCode)
                .startMonth(startMonth.value()).createdBy(createdBy).build());
        return jdbc.queryForObject(PROJECT_SELECT + " WHERE p.id = ?", ProjectRepositoryAdapter::project, saved.getId());
    }

    private static Project project(ResultSet rs, int row) throws SQLException {
        return new Project(rs.getLong("id"), rs.getLong("org_id"), rs.getString("org_name"), rs.getString("region_code"),
                rs.getString("region_name"), rs.getString("start_month"), rs.getString("last_record_month"), rs.getLong("records"));
    }
}
