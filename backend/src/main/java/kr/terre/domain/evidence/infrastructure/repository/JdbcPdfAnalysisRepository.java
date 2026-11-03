package kr.terre.domain.evidence.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.evidence.model.PdfAnalysisRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
public class JdbcPdfAnalysisRepository implements PdfAnalysisRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private static final String SELECT = """
            SELECT a.*,COALESCE(jsonb_agg(c.payload ORDER BY c.ordinal)
                FILTER (WHERE c.ordinal IS NOT NULL),'[]'::jsonb)::text AS candidates
            FROM pdf_analysis a LEFT JOIN pdf_evidence_candidate c ON c.analysis_id=a.id
            """;

    @Override
    @Transactional
    public Claim claim(long uploadId, long orgId, long memberId, String requestHash, String fileHash,
            String extractor, List<PdfAnalysis.Definition> indicators) {
        String token = UUID.randomUUID().toString();
        // 응답 상한 150초보다 긴 임대다. 중단된 실행만 재확보하고 이전 실행의 늦은 저장은 token으로 막는다.
        List<Long> acquired = jdbc.query("""
                INSERT INTO pdf_analysis(upload_id,org_id,requested_by,request_hash,file_sha256,extractor,
                    indicators,status,lease_token,lease_until)
                VALUES(?,?,?,?,?,?,?::jsonb,'PROCESSING',?::uuid,clock_timestamp()+interval '180 seconds')
                ON CONFLICT(upload_id,request_hash) DO UPDATE SET
                    status='PROCESSING',lease_token=excluded.lease_token,lease_until=excluded.lease_until,
                    attempts=pdf_analysis.attempts+1,error_code=NULL,updated_at=clock_timestamp()
                WHERE pdf_analysis.status='FAILED' OR
                    (pdf_analysis.status='PROCESSING' AND pdf_analysis.lease_until<clock_timestamp())
                RETURNING id
                """, (rs, n) -> rs.getLong(1), uploadId, orgId, memberId, requestHash, fileHash, extractor,
                json.writeValueAsString(indicators), token);
        long id = acquired.isEmpty() ? jdbc.queryForObject(
                "SELECT id FROM pdf_analysis WHERE upload_id=? AND request_hash=?", Long.class, uploadId, requestHash)
                : acquired.get(0);
        return new Claim(find(id).orElseThrow(), token, !acquired.isEmpty());
    }

    @Override
    @Transactional
    public boolean complete(long id, String token, PdfAnalysis.Result result) {
        int changed = jdbc.update("""
                UPDATE pdf_analysis SET status=?,page_count=?,error_code=?,warnings=?::jsonb,
                    lease_token=NULL,lease_until=NULL,updated_at=clock_timestamp()
                WHERE id=? AND lease_token=?::uuid AND status='PROCESSING'
                """, result.status().name(), result.pageCount(), result.errorCode(),
                json.writeValueAsString(result.warnings()), id, token);
        if (changed == 0) return false;
        jdbc.update("DELETE FROM pdf_evidence_candidate WHERE analysis_id=?", id);
        for (int i = 0; i < result.candidates().size(); i++) {
            var c = result.candidates().get(i);
            jdbc.update("""
                    INSERT INTO pdf_evidence_candidate(analysis_id,ordinal,indicator_id,page,payload)
                    VALUES(?,?,?,?,?::jsonb)
                    """, id, i, c.indicatorId(), c.page(), json.writeValueAsString(c));
        }
        return true;
    }

    @Override
    public Optional<PdfAnalysis> find(long id) {
        return jdbc.query(SELECT+" WHERE a.id=? GROUP BY a.id", this::map, id).stream().findFirst();
    }

    @Override
    public List<PdfAnalysis> findByUpload(long uploadId) {
        return jdbc.query(SELECT+" WHERE a.upload_id=? GROUP BY a.id ORDER BY a.id DESC", this::map, uploadId);
    }

    private PdfAnalysis map(ResultSet rs, int row) throws SQLException {
        long id = rs.getLong("id");
        List<PdfAnalysis.Candidate> candidates = json.readValue(rs.getString("candidates"),
                json.getTypeFactory().constructCollectionType(List.class, PdfAnalysis.Candidate.class));
        List<PdfAnalysis.Definition> definitions = json.readValue(rs.getString("indicators"),
                json.getTypeFactory().constructCollectionType(List.class, PdfAnalysis.Definition.class));
        List<String> warnings = json.readValue(rs.getString("warnings"),
                json.getTypeFactory().constructCollectionType(List.class, String.class));
        return new PdfAnalysis(id, rs.getLong("upload_id"), rs.getLong("org_id"),
                PdfAnalysis.Status.valueOf(rs.getString("status")), rs.getString("extractor"), rs.getInt("page_count"),
                rs.getString("error_code"), warnings, candidates, definitions, rs.getString("file_sha256"),
                rs.getInt("attempts"), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class));
    }
}
