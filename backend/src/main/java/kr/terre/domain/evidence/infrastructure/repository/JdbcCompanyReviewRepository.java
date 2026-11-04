package kr.terre.domain.evidence.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.terre.domain.evidence.model.CompanyEvidenceReview;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.*;
import kr.terre.domain.evidence.model.CompanyReviewRepository;
import kr.terre.domain.evidence.model.CompanyReviewBusy;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
public class JdbcCompanyReviewRepository implements CompanyReviewRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    @Override @Transactional
    public Claim claim(long orgId,long memberId,Captured input,boolean retry) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(?)",Object.class,8_045_135_000_000L+orgId);
        Long busy=jdbc.queryForObject("""
                SELECT count(*) FROM company_evidence_review WHERE org_id=? AND status='PROCESSING'
                  AND lease_until>clock_timestamp() AND input_hash<>?
                """,Long.class,orgId,input.fingerprint());
        if(busy>0) throw new CompanyReviewBusy();
        String token=UUID.randomUUID().toString();
        List<Long> ids=jdbc.query("""
                INSERT INTO company_evidence_review(org_id,requested_by,input_hash,snapshot,status,lease_token,lease_until)
                VALUES(?,?,?,?::jsonb,'PROCESSING',?::uuid,clock_timestamp()+interval '930 seconds')
                ON CONFLICT(org_id,input_hash) DO UPDATE SET
                  status='PROCESSING',lease_token=excluded.lease_token,lease_until=excluded.lease_until,
                  attempts=company_evidence_review.attempts+1,error_code=NULL,updated_at=clock_timestamp()
                WHERE company_evidence_review.status='FAILED'
                   OR (company_evidence_review.status='PROCESSING' AND company_evidence_review.lease_until<clock_timestamp())
                   OR (? AND company_evidence_review.status='PARTIAL')
                RETURNING id
                """,(r,n)->r.getLong(1),orgId,memberId,input.fingerprint(),json.writeValueAsString(input.snapshot()),token,retry);
        long id=ids.isEmpty()?jdbc.queryForObject("SELECT id FROM company_evidence_review WHERE org_id=? AND input_hash=?",
                Long.class,orgId,input.fingerprint()):ids.get(0);
        return new Claim(find(id).orElseThrow(),token,!ids.isEmpty());
    }

    @Override @Transactional
    public boolean checkpoint(long id,String token,Phase phase,List<DocumentResult> documents,List<Finding> findings,List<String> issues) {
        return jdbc.update("""
                UPDATE company_evidence_review SET phase=?,documents=?::jsonb,findings=?::jsonb,issues=?::jsonb,
                  lease_until=clock_timestamp()+interval '930 seconds',updated_at=clock_timestamp()
                WHERE id=? AND lease_token=?::uuid AND status='PROCESSING' AND lease_until>=clock_timestamp()
                """,phase.name(),json.writeValueAsString(documents),json.writeValueAsString(findings),
                json.writeValueAsString(issues),id,token)==1;
    }

    @Override @Transactional
    public void finish(long id,String token,Status status,String errorCode) {
        jdbc.update("""
                UPDATE company_evidence_review SET status=?,phase='DONE',error_code=?,lease_token=NULL,lease_until=NULL,
                  updated_at=clock_timestamp() WHERE id=? AND lease_token=?::uuid AND status='PROCESSING'
                """,status.name(),errorCode,id,token);
    }
    @Override public Optional<CompanyEvidenceReview> find(long id) {
        return jdbc.query("SELECT * FROM company_evidence_review WHERE id=?",this::map,id).stream().findFirst();
    }
    @Override public List<History> list(long orgId) {
        return jdbc.query("""
                SELECT id,org_id,status,phase,snapshot->'criteria'->>'periodStart' AS period_start,
                  snapshot->'criteria'->>'periodEnd' AS period_end,snapshot->>'analyzerVersion' AS analyzer_version,
                  attempts,error_code,created_at,updated_at
                FROM company_evidence_review WHERE org_id=? ORDER BY id DESC LIMIT 20
                """,(r,n) -> new History(r.getLong("id"),r.getLong("org_id"),Status.valueOf(r.getString("status")),
                Phase.valueOf(r.getString("phase")),new Criteria(java.time.LocalDate.parse(r.getString("period_start")),
                java.time.LocalDate.parse(r.getString("period_end"))),r.getString("analyzer_version"),r.getInt("attempts"),
                r.getString("error_code"),r.getObject("created_at",OffsetDateTime.class),r.getObject("updated_at",OffsetDateTime.class)),orgId);
    }
    private CompanyEvidenceReview map(ResultSet r,int row) throws SQLException {
        return new CompanyEvidenceReview(r.getLong("id"),r.getLong("org_id"),Status.valueOf(r.getString("status")),
                Phase.valueOf(r.getString("phase")),r.getString("input_hash"),
                json.readValue(r.getString("snapshot"),Snapshot.class),
                read(r.getString("documents"),DocumentResult.class),read(r.getString("findings"),Finding.class),
                read(r.getString("issues"),String.class),r.getString("error_code"),r.getInt("attempts"),
                r.getObject("created_at",OffsetDateTime.class),r.getObject("updated_at",OffsetDateTime.class));
    }
    private <T> List<T> read(String content,Class<T> type) {
        return json.readValue(content,json.getTypeFactory().constructCollectionType(List.class,type));
    }
}
