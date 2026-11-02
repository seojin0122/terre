package kr.terre.domain.assessment.infrastructure.repository;

import java.util.Map;
import kr.terre.domain.assessment.model.AssessmentVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
class JdbcAssessmentVersionRepository implements AssessmentVersionRepository {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    @Override public long transactionId() { return db.queryForObject("SELECT txid_current()", Long.class); }

    @Override
    public boolean recordFresh(long assessmentId, Map<String, Long> versions) {
        return db.update("""
                UPDATE assessment SET table_versions=?::jsonb
                WHERE id=? AND xmin=pg_current_xact_id()::xid AND created_at=transaction_timestamp()
                  AND table_versions='{}'::jsonb AND result_snapshot IS NULL
                """, json.writeValueAsString(versions), assessmentId) == 1;
    }
}
