package kr.terre.domain.setting.infrastructure.repository;

import kr.terre.domain.setting.model.IssueAccessRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcIssueAccessRepository implements IssueAccessRepository {
    private final JdbcTemplate db;
    @Override public Snapshot find(Long organizationId) {
        return db.queryForObject("""
                SELECT (SELECT value FROM app_setting WHERE key='plan.paywall_enabled') enabled,
                       (SELECT value FROM app_setting WHERE key='plan.free.issue_groups') groups,
                       (SELECT value FROM app_setting WHERE key='plan.free.issue_limit') issue_limit,
                       (SELECT plan FROM organization WHERE id=?) organization_plan
                """,(rs,n)->new Snapshot(rs.getString("enabled"),rs.getString("groups"),
                rs.getString("issue_limit"),rs.getString("organization_plan")),organizationId);
    }
}
