package kr.terre.domain.species.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import kr.terre.domain.species.model.Candidate;
import kr.terre.domain.species.model.CandidateHistory;
import kr.terre.domain.species.model.CandidateRepository;
import kr.terre.domain.species.model.CandidateReview;
import kr.terre.domain.species.model.CandidateSourceKind;
import kr.terre.domain.species.model.CandidateStatus;
import kr.terre.domain.species.model.DocumentSpeciesScreener;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class JdbcCandidateRepository implements CandidateRepository {
    private static final String SELECT = """
            SELECT c.*, r.full_name AS region_name,
                   CASE WHEN p.id IS NULL THEN NULL ELSE o.name || ' · ' || pr.full_name END AS project,
                   u.name AS reviewer_name
            FROM species_candidate c JOIN admin_region r ON r.code=c.region_code
            LEFT JOIN customer_project p ON p.id=c.project_id LEFT JOIN organization o ON o.id=p.org_id
            LEFT JOIN admin_region pr ON pr.code=p.region_code LEFT JOIN member u ON u.id=c.reviewed_by
            """;
    private final JdbcTemplate db;

    @Override
    public List<Candidate> list(CandidateStatus status, Long projectId, CandidateSourceKind sourceKind, int limit) {
        return safely(() -> db.query(SELECT + """
                WHERE (?::text IS NULL OR c.status=?) AND (?::bigint IS NULL OR c.project_id=?)
                  AND (?::text IS NULL OR c.source_kind=?) ORDER BY c.created_at DESC,c.id DESC LIMIT ?
                """, this::row, name(status), name(status), projectId, projectId, name(sourceKind), name(sourceKind), limit));
    }

    @Override
    public Map<CandidateStatus, Long> counts() {
        return safely(() -> {
            Map<CandidateStatus, Long> counts = new EnumMap<>(CandidateStatus.class);
            for (CandidateStatus status : CandidateStatus.values()) counts.put(status, 0L);
            db.query("SELECT status,count(*) AS total FROM species_candidate GROUP BY status", rs -> {
                counts.put(CandidateStatus.valueOf(rs.getString("status")), rs.getLong("total"));
            });
            return counts;
        });
    }

    @Override public List<Candidate> findAll(List<Long> ids) { return find(ids, false); }
    @Override public List<Candidate> lock(List<Long> ids) { return find(ids, true); }

    private List<Candidate> find(List<Long> ids, boolean lock) {
        if (ids.isEmpty()) return List.of();
        String array = "{" + String.join(",", ids.stream().map(String::valueOf).toList()) + "}";
        return safely(() -> db.query(SELECT + " WHERE c.id=ANY(?::bigint[]) ORDER BY c.id"
                + (lock ? " FOR UPDATE OF c" : ""), this::row, array));
    }

    @Override
    public void review(List<Candidate> changed, CandidateReview review, long reviewerId) {
        if (changed.isEmpty()) return;
        safely(() -> {
            int[][] counts = db.batchUpdate("""
                    WITH updated AS (
                      UPDATE species_candidate SET status=?,status_comment=?,reviewed_by=?,reviewed_at=clock_timestamp()
                      WHERE id=? RETURNING id,status,status_comment,reviewed_by,reviewed_at
                    )
                    INSERT INTO candidate_review_log(candidate_id,from_status,to_status,comment,reviewed_by,reviewed_at)
                    SELECT id,?,status,status_comment,reviewed_by,reviewed_at FROM updated
                    """, changed, 1000, (ps, candidate) -> {
                ps.setString(1, review.status().name()); ps.setString(2, review.comment());
                ps.setLong(3, reviewerId); ps.setLong(4, candidate.id()); ps.setString(5, candidate.status().name());
            });
            if (Arrays.stream(counts).flatMapToInt(Arrays::stream).anyMatch(count -> count != 1))
                throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
            return null;
        });
    }

    @Override
    public List<CandidateHistory> history(long id) {
        return safely(() -> db.query("""
                SELECT l.*,u.name AS reviewer_name FROM candidate_review_log l LEFT JOIN member u ON u.id=l.reviewed_by
                WHERE l.candidate_id=? ORDER BY l.reviewed_at,l.id
                """, (rs, n) -> new CandidateHistory(CandidateStatus.valueOf(rs.getString("from_status")),
                CandidateStatus.valueOf(rs.getString("to_status")), rs.getString("comment"), rs.getString("reviewer_name"),
                rs.getObject("reviewed_at", OffsetDateTime.class)), id));
    }

    @Override
    public Optional<String> filePath(long id) {
        return safely(() -> db.query("SELECT file_path FROM species_candidate WHERE id=? AND file_path IS NOT NULL",
                (rs, n) -> rs.getString(1), id).stream().findFirst());
    }

    @Override
    public List<DocumentSpeciesScreener.Name> endangeredNames() {
        return safely(() -> db.query("""
                SELECT ktsn,btrim(korean_name),endangered_grade FROM species
                WHERE endangered_grade IS NOT NULL AND nullif(btrim(korean_name),'') IS NOT NULL ORDER BY ktsn
                """, (rs, n) -> new DocumentSpeciesScreener.Name(rs.getString(1), rs.getString(2), rs.getString(3))));
    }

    @Override
    @Transactional
    public int insertDocument(DocumentUpload upload, String extractor, List<DocumentSpeciesScreener.Mention> mentions) {
        return safely(() -> {
            // The document index and the existing public-source constraint can both match a retry.
            if (db.queryForList("SELECT id FROM customer_project WHERE id=? FOR NO KEY UPDATE",
                    Long.class, upload.projectId()).isEmpty()) throw new CustomException(ErrorCode.PROJECT_NOT_FOUND);
            int created = 0;
            for (var mention : mentions.stream().sorted(java.util.Comparator.comparing(DocumentSpeciesScreener.Mention::ktsn)
                    .thenComparing(DocumentSpeciesScreener.Mention::page)).toList()) {
                String source = "doc:" + upload.projectId() + ":" + upload.sha256() + ":" + mention.ktsn();
                created += db.update("""
                        INSERT INTO species_candidate (region_code,project_id,ktsn,species_name,grade,source_kind,
                            source_label,source_ref,quote,mention_count,extractor,file_path,status,created_by,document_name)
                        VALUES (?,?,?,?,?,'DOCUMENT',?,?,?,?,?,?,'UNREVIEWED',?,?)
                        ON CONFLICT (project_id,source_label,source_ref) WHERE document_name IS NOT NULL DO NOTHING
                        """, upload.regionCode(), upload.projectId(), mention.ktsn(), mention.name(), mention.grade(),
                        source, mention.page(), mention.quote(), mention.count(), extractor, upload.filePath(),
                        upload.memberId(), upload.displayName());
            }
            logDocument(upload, true, created, "종 후보 " + created + "건");
            return created;
        });
    }

    @Override
    public void logDocumentFailure(DocumentUpload upload) {
        safely(() -> logDocument(upload, false, null, "종 후보 문서를 처리하지 못했습니다."));
    }

    private int logDocument(DocumentUpload upload, boolean saved, Integer rows, String message) {
        return db.update("""
                INSERT INTO upload_log(kind,file_name,size_bytes,uploaded_by,project_id,saved,rows_saved,message)
                VALUES('EVIDENCE_DOC',?,?,?,?,?,?,?)
                """, upload.displayName(), upload.sizeBytes(), upload.memberId(), upload.projectId(), saved, rows, message);
    }

    @Override
    public Set<String> approvedSpecies(String regionCode) {
        return safely(() -> new HashSet<>(db.queryForList("""
                SELECT DISTINCT ktsn FROM species_candidate WHERE region_code=? AND status='KEEP' AND ktsn IS NOT NULL
                """, String.class, regionCode)));
    }

    private Candidate row(ResultSet rs, int index) throws SQLException {
        return new Candidate(rs.getLong("id"), rs.getString("region_code"), rs.getString("region_name"),
                rs.getObject("project_id", Long.class), rs.getString("project"), rs.getString("ktsn"),
                rs.getString("species_name"), rs.getString("grade"), CandidateSourceKind.valueOf(rs.getString("source_kind")),
                rs.getString("document_name") == null ? rs.getString("source_label") : rs.getString("document_name"),
                rs.getString("source_ref"), rs.getString("quote"),
                rs.getObject("mention_count", Integer.class), rs.getObject("observed_year", Integer.class),
                rs.getString("license"), rs.getString("extractor"), rs.getString("file_path") != null,
                CandidateStatus.valueOf(rs.getString("status")), rs.getString("status_comment"), rs.getString("reviewer_name"),
                rs.getObject("reviewed_at", OffsetDateTime.class), rs.getObject("created_at", OffsetDateTime.class));
    }

    private static String name(Enum<?> value) { return value == null ? null : value.name(); }

    private static <T> T safely(Supplier<T> operation) {
        try { return operation.get(); }
        catch (DataAccessException e) {
            // SQL 예외에는 후보 원문·검토 메모가 포함될 수 있어 응답과 상세 로그에 전달하지 않는다.
            throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }
}
