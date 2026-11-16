package kr.terre.renewal.docai;

import kr.terre.renewal.material.MaterialRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** AI 문서 분석 표(rnw_doc_analysis · _page · _unit · _candidate · rnw_doc_ocr_job) */
@Repository("renewalDocAnalysisRepository")
public class DocAnalysisRepository {

    private static final int OCR_MAX_ATTEMPTS = 3;

    private final JdbcTemplate db;
    private final org.springframework.transaction.support.TransactionTemplate tx;
    private final MaterialRepository materials;

    public DocAnalysisRepository(JdbcTemplate db, org.springframework.transaction.support.TransactionTemplate tx, MaterialRepository materials) {
        this.db = db;
        this.tx = tx;
        this.materials = materials;
    }

    /** 이 작업자가 아직 실행을 맡고 있으면 실행 행을 잠근다(같은 트랜잭션 안에서만 쓴다) */
    private boolean lockHeld(long id, UUID token) {
        var run = run(id).orElse(null);
        if (run == null) return false;
        if (!authorized(run, true)) {
            fail(id, token, "FAILED", "DOCUMENT_ACCESS_REVOKED");
            return false;
        }
        return !db.query("SELECT id FROM rnw_doc_analysis WHERE id = ? AND lease_token = ? AND lease_until > now() FOR UPDATE",
                (rs, i) -> rs.getLong(1), id, token).isEmpty();
    }

    /** 실행 한 건의 머리 */
    public record Run(long id, long orgId, long siteId, long materialId, long fileId, String fileSha256, String framework,
                      String indicatorDefs, String analyzerVersion, String status, String phase, Integer pageCount,
                      Integer pagesText, Integer pagesScan, String errorCode, int attempts, int calls, long inputTokens,
                      long outputTokens, String createdAt, String startedAt, String finishedAt, String seenAt,
                      String fileName, String siteName, String materialKind, String storagePath, String title, boolean archived,
                      long revisionId, Long requestedBy, boolean consultantRequested, Long consultantProjectId) {
    }

    public record Page(int page, String kind, int chars, int images, String aiState, String ocrState, String errorCode) {
    }

    public record Unit(int seq, int firstPage, int lastPage, String status, String errorCode, int attempts, String facts,
                       Integer ms, String finishedAt) {
    }

    public record Candidate(int ordinal, int unitSeq, long indicatorId, int page, String quote, String reason, String valueText,
                            String statementKind, String period, String scope, String measurements, String ranges, String source,
                            String checkState, String regions, String ocrReading, String reviewNotes, String dismissedAt,
                            String approvedAt) {
    }

    /** 새로 저장할 후보(순번은 저장할 때 붙인다) */
    public record NewCandidate(long indicatorId, int page, String quote, String reason, String valueText, String statementKind,
                               String period, String scope, String measurements, String ranges, String source, String checkState,
                               String regions, String reviewNotes) {
    }

    public record OcrJob(long id, long analysisId, int page, UUID lease, String storagePath, String sha256, String mime) {
    }

    public record OcrResult(UUID lease, String blocks) {
    }

    private static final String RUN_SELECT = """
            SELECT a.id, a.org_id, a.site_id, a.material_id, a.file_id, a.file_sha256, a.framework, a.indicator_defs::text AS defs,
                   a.analyzer_version, a.status, a.phase, a.page_count, a.pages_text, a.pages_scan, a.error_code, a.attempts,
                   a.calls, a.input_tokens, a.output_tokens, a.created_at::text AS created_at, a.started_at::text AS started_at,
                   a.finished_at::text AS finished_at, a.seen_at::text AS seen_at, f.file_name, s.name AS site_name,
                   m.kind AS material_kind, f.storage_path, m.title, m.archived_at IS NOT NULL AS archived,
                   f.revision_id, a.requested_by, a.consultant_requested, a.consultant_project_id
              FROM rnw_doc_analysis a
              JOIN rnw_material_file f ON f.id = a.file_id
              JOIN rnw_material_revision r ON r.id = f.revision_id AND r.material_id = a.material_id
              JOIN rnw_material m ON m.id = a.material_id AND m.site_id = a.site_id AND m.org_id = a.org_id
              JOIN site s ON s.id = a.site_id
            """;

    private static Run run(ResultSet rs, int i) throws SQLException {
        return new Run(rs.getLong("id"), rs.getLong("org_id"), rs.getLong("site_id"), rs.getLong("material_id"),
                rs.getLong("file_id"), rs.getString("file_sha256"), rs.getString("framework"), rs.getString("defs"),
                rs.getString("analyzer_version"), rs.getString("status"), rs.getString("phase"),
                (Integer) rs.getObject("page_count"), (Integer) rs.getObject("pages_text"), (Integer) rs.getObject("pages_scan"),
                rs.getString("error_code"), rs.getInt("attempts"), rs.getInt("calls"), rs.getLong("input_tokens"),
                rs.getLong("output_tokens"), rs.getString("created_at"), rs.getString("started_at"), rs.getString("finished_at"),
                rs.getString("seen_at"), rs.getString("file_name"), rs.getString("site_name"), rs.getString("material_kind"),
                rs.getString("storage_path"), rs.getString("title"), rs.getBoolean("archived"),
                rs.getLong("revision_id"), rs.getObject("requested_by", Long.class), rs.getBoolean("consultant_requested"),
                rs.getObject("consultant_project_id", Long.class));
    }

    public Optional<Run> run(long id) {
        return db.query(RUN_SELECT + " WHERE a.id = ?", DocAnalysisRepository::run, id).stream().findFirst();
    }

    /** 확장자가 아닌 등록 때 확인한 실제 형식으로 이미지 분석·미리보기 경로를 고른다. */
    public String sourceMime(long id) {
        return db.query("SELECT f.mime FROM rnw_doc_analysis a JOIN rnw_material_file f ON f.id=a.file_id WHERE a.id=?",
                (rs, i) -> rs.getString(1), id).stream().findFirst().orElse("application/pdf");
    }

    /** 이미지의 글자 읽기가 끝나기를 기다리는 동안 다른 분석에도 차례를 준다. */
    public void waitForOcr(long id, UUID token) {
        db.update("UPDATE rnw_doc_analysis SET lease_until=now(),next_retry_at=now()+interval '3 seconds' WHERE id=? AND lease_token=? AND lease_until>now() AND status='RUNNING'", id, token);
    }

    Optional<Run> lockRun(long id) {
        return db.query(RUN_SELECT + " WHERE a.id = ? FOR UPDATE OF a", DocAnalysisRepository::run, id).stream().findFirst();
    }

    boolean stillAuthorized(Run run) {
        return authorized(run, false);
    }

    private boolean authorized(Run run, boolean lock) {
        if (!run.consultantRequested()) return true;
        if (run.requestedBy() == null || run.consultantProjectId() == null) return false;
        var document = lock
                ? materials.lockConsultantDocument(run.requestedBy(), run.materialId(), run.consultantProjectId())
                : materials.consultantDocument(run.requestedBy(), run.materialId(), run.consultantProjectId());
        return document.filter(m -> m.currentRevisionId() == run.revisionId()).isPresent();
    }

    public Optional<Long> sameRun(long fileId, String defsHash, String version) {
        return db.query("SELECT id FROM rnw_doc_analysis WHERE file_id = ? AND defs_hash = ? AND analyzer_version = ?",
                (rs, i) -> rs.getLong(1), fileId, defsHash, version).stream().findFirst();
    }

    public long insertRun(long orgId, long siteId, long materialId, long fileId, String sha, String framework, String defsJson,
                          String defsHash, String version, long userId) {
        return insertRun(orgId, siteId, materialId, fileId, sha, framework, defsJson, defsHash, version, userId, null);
    }

    public long insertRun(long orgId, long siteId, long materialId, long fileId, String sha, String framework, String defsJson,
                          String defsHash, String version, long userId, Long consultantProjectId) {
        return db.query("""
                INSERT INTO rnw_doc_analysis (org_id, site_id, material_id, file_id, file_sha256, framework, indicator_defs, defs_hash,
                                          analyzer_version, requested_by, consultant_requested, consultant_project_id, attempts)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, 1)
                ON CONFLICT (file_id, defs_hash, analyzer_version) DO NOTHING RETURNING id""",
                (rs, i) -> rs.getLong(1),
                orgId, siteId, materialId, fileId, sha, framework, defsJson, defsHash, version, userId,
                consultantProjectId != null, consultantProjectId)
                .stream().findFirst().orElseGet(() -> sameRun(fileId, defsHash, version).orElseThrow());
    }

    public long requestImageOcr(long orgId, long siteId, long materialId, long fileId, String sha, long userId) {
        String version = "pp-ocrv5-image-v1";
        String hash = DocAnalysisService.sha256("OCR");
        List<Long> inserted = db.query("""
                INSERT INTO rnw_doc_analysis (org_id, site_id, material_id, file_id, file_sha256, framework, indicator_defs, defs_hash,
                                             analyzer_version, requested_by, attempts, page_count, pages_text, pages_scan)
                VALUES (?, ?, ?, ?, ?, 'OCR', '[]'::jsonb, ?, ?, ?, 1, 1, 0, 1)
                ON CONFLICT (file_id, defs_hash, analyzer_version) DO NOTHING RETURNING id""",
                (rs, i) -> rs.getLong(1), orgId, siteId, materialId, fileId, sha, hash, version, userId);
        if (inserted.isEmpty()) return sameRun(fileId, hash, version).orElseThrow();
        long id = inserted.get(0);
        db.update("INSERT INTO rnw_doc_analysis_page (analysis_id, page, kind, images) VALUES (?, 1, 'SCAN', 1)", id);
        enqueueOcr(id, 1);
        return id;
    }

    /** AI 처리뿐 아니라 OCR·인용 대조가 남은 작업도 완료 알림 정리 대상에서 제외한다. */
    private static final String NOTIFICATION_BUSY = """
            (a.status IN ('QUEUED', 'RUNNING')
             OR EXISTS (SELECT 1 FROM rnw_doc_ocr_job j WHERE j.analysis_id = a.id AND j.status IN ('QUEUED', 'RUNNING'))
             OR EXISTS (SELECT 1 FROM rnw_doc_analysis_candidate c WHERE c.analysis_id = a.id
                         AND c.dismissed_at IS NULL AND c.check_state = 'IMAGE_ONLY'))
            """;

    /** 진행 중 작업을 먼저 보이고, 읽음 처리한 완료 알림은 다시 표시하지 않는다. 지난 분석은 ofMaterial에 남는다. */
    public List<Run> active(long orgId) {
        return db.query(RUN_SELECT + " WHERE a.org_id = ? AND m.archived_at IS NULL AND (" + NOTIFICATION_BUSY
                + " OR (a.seen_at IS NULL AND a.finished_at > now() - interval '3 days'))"
                + " ORDER BY CASE WHEN " + NOTIFICATION_BUSY + " THEN 0 ELSE 1 END, a.created_at DESC LIMIT 10",
                DocAnalysisRepository::run, orgId);
    }

    /** 현재 기업의 완료 알림만 한 번에 읽음 처리한다. 분석·후보·원본·진행 중 작업은 지우지 않는다. */
    public int clearFinishedNotifications(long orgId) {
        return db.update("UPDATE rnw_doc_analysis a SET seen_at = now() WHERE a.org_id = ?"
                + " AND a.seen_at IS NULL AND a.finished_at > now() - interval '3 days' AND NOT " + NOTIFICATION_BUSY
                + " AND EXISTS (SELECT 1 FROM rnw_material m WHERE m.id = a.material_id AND m.archived_at IS NULL)", orgId);
    }

    public List<Run> ofMaterial(long materialId) {
        return db.query(RUN_SELECT + " WHERE a.material_id = ? AND m.archived_at IS NULL ORDER BY a.created_at DESC", DocAnalysisRepository::run, materialId);
    }

    /** 분석할 수 있는 문서 원본과 본인에게 허용된 최근 분석. 이미지는 기업의 명시 요청에서만 포함한다. */
    public record Source(long materialId, long siteId, String siteName, String kind, Integer reportYear, long fileId, String fileName,
                         long sizeBytes, String sha256, String storagePath, String createdAt, Long lastAnalysisId, String lastStatus,
                         String title, long revisionId, String mime) {
    }

    public List<Source> sources(long orgId, Long siteId) {
        return sources(orgId, siteId, null, false);
    }

    public List<Source> sources(long orgId, Long siteId, boolean includeImages) {
        return sources(orgId, siteId, null, includeImages);
    }

    List<Source> sources(long orgId, Long siteId, Long consultantId) {
        return sources(orgId, siteId, consultantId, false);
    }

    List<Source> sources(long orgId, Long siteId, Long consultantId, boolean includeImages) {
        return db.query("""
                SELECT m.id, m.site_id, s.name, m.kind, r.report_year, f.id AS file_id, f.file_name, f.size_bytes, f.sha256,
                       f.storage_path, m.created_at::text AS created_at,
                       last.id AS last_id, last.status AS last_status, m.title, r.id, f.mime
                  FROM rnw_material m
                  JOIN site s ON s.id = m.site_id
                  JOIN rnw_material_revision r ON r.id = m.current_revision_id
                  JOIN rnw_material_file f ON f.revision_id = r.id AND f.role = 'ORIGINAL'
                    AND (lower(f.file_name) LIKE '%.pdf' OR (? AND m.kind = 'DOCUMENT' AND f.mime IN ('image/jpeg', 'image/png')))
                  LEFT JOIN LATERAL (
                    SELECT a.id, a.status FROM rnw_doc_analysis a
                     WHERE a.file_id = f.id AND (?::bigint IS NULL OR (
                        a.consultant_requested AND a.requested_by = ? AND a.consultant_project_id = r.consultant_project_id))
                     ORDER BY a.created_at DESC, a.id DESC LIMIT 1
                  ) last ON true
                 WHERE m.org_id = ? AND m.archived_at IS NULL AND m.kind IN ('DOCUMENT', 'POST_EIA')
                   AND (?::bigint IS NULL OR m.site_id = ?)
                   AND (?::bigint IS NULL OR f.mime = 'application/pdf'
                        OR (? AND m.kind = 'DOCUMENT' AND f.mime IN ('image/jpeg','image/png')))
                 ORDER BY m.created_at DESC""",
                (rs, i) -> new Source(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), (Integer) rs.getObject(5),
                        rs.getLong(6), rs.getString(7), rs.getLong(8), rs.getString(9), rs.getString(10), rs.getString(11),
                        (Long) rs.getObject(12), rs.getString(13), rs.getString(14), rs.getLong(15), rs.getString(16)),
                includeImages, consultantId, consultantId, orgId, siteId, siteId, consultantId, includeImages);
    }

    // ── 작업자 ─────────────────────────────────────────────

    /** 처리할 실행 하나를 임대한다(다른 작업자가 잡고 있지 않거나 임대가 끝난 것) */
    public Optional<Long> claim(UUID token, int leaseSeconds) {
        return db.query("""
                UPDATE rnw_doc_analysis SET lease_token = ?, lease_until = now() + make_interval(secs => ?), status = 'RUNNING',
                       started_at = coalesce(started_at, now()), updated_at = now()
                 WHERE id = (SELECT id FROM rnw_doc_analysis
                              WHERE status IN ('QUEUED', 'RUNNING') AND framework <> 'OCR' AND (lease_until IS NULL OR lease_until < now())
                                AND (next_retry_at IS NULL OR next_retry_at <= now())
                              ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED)
                RETURNING id""", (rs, i) -> rs.getLong(1), token, leaseSeconds).stream().findFirst();
    }

    /** 이 토큰이 아직 임대를 갖고 있는지(늦게 온 결과가 새 작업을 덮지 않게) */
    public boolean holds(long id, UUID token) {
        return db.queryForObject("SELECT count(*) FROM rnw_doc_analysis WHERE id = ? AND lease_token = ? AND lease_until > now()",
                Integer.class, id, token) > 0;
    }

    public void release(long id, UUID token) {
        db.update("UPDATE rnw_doc_analysis SET lease_until = now(), updated_at = now() WHERE id = ? AND lease_token = ? AND lease_until > now() AND status = 'RUNNING'", id, token);
    }

    /** 유효한 현재 임대만 실패를 기록한다. 이전 작업자의 늦은 오류는 새 임대/일정을 바꾸지 않는다. */
    public int deferFailure(long id, UUID token, String code) {
        return db.update("""
                WITH retry AS (
                    SELECT id, automatic_failures + 1 AS failures,
                           ?::integer AS max_failures, ?::integer AS first_delay, ?::integer AS max_delay
                      FROM rnw_doc_analysis
                     WHERE id = ? AND lease_token = ? AND lease_until > now() AND status = 'RUNNING'
                     FOR UPDATE
                )
                UPDATE rnw_doc_analysis a
                   SET automatic_failures = retry.failures,
                       status = CASE WHEN retry.failures >= retry.max_failures THEN 'FAILED' ELSE a.status END,
                       phase = CASE WHEN retry.failures >= retry.max_failures THEN 'DONE' ELSE a.phase END,
                       next_retry_at = CASE WHEN retry.failures >= retry.max_failures THEN NULL
                           ELSE now() + make_interval(secs => least(retry.max_delay,
                               retry.first_delay * power(2, least(retry.failures - 1, 10)))::integer) END,
                       error_code = ?,
                       finished_at = CASE WHEN retry.failures >= retry.max_failures THEN now() ELSE NULL END,
                       lease_until = now(), updated_at = now(), seen_at = NULL
                  FROM retry WHERE a.id = retry.id
                """, DocAnalysisRetryPolicy.MAX_CONSECUTIVE_FAILURES, DocAnalysisRetryPolicy.FIRST_DELAY_SECONDS,
                DocAnalysisRetryPolicy.MAX_DELAY_SECONDS, id, token, code);
    }

    public int fail(long id, UUID token, String status, String code) {
        return db.update("""
                UPDATE rnw_doc_analysis SET status = ?, phase = 'DONE', error_code = ?, finished_at = now(), lease_until = now(),
                       updated_at = now(), seen_at = NULL, next_retry_at = NULL
                 WHERE id = ? AND lease_token = ? AND lease_until > now() AND status = 'RUNNING'""", status, code, id, token);
    }

    /** 파일 검사 결과(쪽 · 단위)를 한 번에 저장한다. 임대를 잃은 작업자면 쓰지 않고 false */
    public boolean saveInspection(long id, UUID token, int pageCount, int text, int scan, List<Page> pages, List<int[]> units) {
        return Boolean.TRUE.equals(tx.execute(st -> {
            if (!lockHeld(id, token)) return false;
            writeInspection(id, pageCount, text, scan, pages, units);
            return true;
        }));
    }

    private void writeInspection(long id, int pageCount, int text, int scan, List<Page> pages, List<int[]> units) {
        db.update("""
                UPDATE rnw_doc_analysis SET page_count = ?, pages_text = ?, pages_scan = ?, phase = 'AI',
                       automatic_failures = 0, next_retry_at = NULL, error_code = NULL, updated_at = now() WHERE id = ?""",
                pageCount, text, scan, id);
        db.batchUpdate("INSERT INTO rnw_doc_analysis_page (analysis_id, page, kind, chars, images) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                pages, 200, (ps, p) -> {
                    ps.setLong(1, id);
                    ps.setInt(2, p.page());
                    ps.setString(3, p.kind());
                    ps.setInt(4, p.chars());
                    ps.setInt(5, p.images());
                });
        db.batchUpdate("INSERT INTO rnw_doc_analysis_unit (analysis_id, seq, first_page, last_page) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
                units, 200, (ps, u) -> {
                    ps.setLong(1, id);
                    ps.setInt(2, u[0]);
                    ps.setInt(3, u[1]);
                    ps.setInt(4, u[2]);
                });
    }

    public Optional<Unit> nextUnit(long id) {
        return db.query("""
                SELECT seq, first_page, last_page, status, error_code, attempts, facts::text AS facts, ms, finished_at::text AS finished_at
                  FROM rnw_doc_analysis_unit WHERE analysis_id = ? AND status = 'WAIT' ORDER BY attempts, seq LIMIT 1""",
                DocAnalysisRepository::unit, id).stream().findFirst();
    }

    private static Unit unit(ResultSet rs, int i) throws SQLException {
        return new Unit(rs.getInt("seq"), rs.getInt("first_page"), rs.getInt("last_page"), rs.getString("status"),
                rs.getString("error_code"), rs.getInt("attempts"), rs.getString("facts"), (Integer) rs.getObject("ms"),
                rs.getString("finished_at"));
    }

    /** 단위 결과 저장. 후보는 지금 마지막 순번 뒤에 붙인다. 쪽 상태 · 사용량도 같이 바꾼다 */
    /**
     * 단위 하나의 결과(단위 상태 · 쪽 상태 · 후보 · 사용량)를 한 트랜잭션으로 저장한다.
     * 중간에 실패하면 모두 되돌려 단위가 '기다림'으로 남고 다음 차례에 다시 읽는다(후보만 빠진 채 끝남으로 남지 않게).
     * 임대를 잃은 늦은 작업자는 쓰지 않고 false 를 돌려준다
     */
    public boolean saveUnit(long id, UUID token, int seq, String status, String errorCode, String factsJson, int ms,
                            List<NewCandidate> cands, int calls, long in, long out, String pageState, String pageError) {
        return Boolean.TRUE.equals(tx.execute(st -> {
            if (!lockHeld(id, token)) return false;
            writeUnit(id, seq, status, errorCode, factsJson, ms, cands, calls, in, out, pageState, pageError);
            return true;
        }));
    }

    private void writeUnit(long id, int seq, String status, String errorCode, String factsJson, int ms, List<NewCandidate> cands,
                           int calls, long in, long out, String pageState, String pageError) {
        db.update("""
                UPDATE rnw_doc_analysis_unit SET status = ?, error_code = ?, attempts = attempts + 1, facts = coalesce(?::jsonb, facts),
                       ms = ?, finished_at = now() WHERE analysis_id = ? AND seq = ?""",
                status, errorCode, factsJson, ms, id, seq);
        db.update("""
                UPDATE rnw_doc_analysis_page p SET ai_state = ?, error_code = ?
                  FROM rnw_doc_analysis_unit u WHERE u.analysis_id = ? AND u.seq = ? AND p.analysis_id = u.analysis_id
                   AND p.page BETWEEN u.first_page AND u.last_page""", pageState, pageError, id, seq);
        Integer last = db.queryForObject("SELECT max(ordinal) FROM rnw_doc_analysis_candidate WHERE analysis_id = ?", Integer.class, id);
        int next = last == null ? 0 : last + 1;
        List<Object[]> rows = new ArrayList<>();
        for (NewCandidate c : cands) {
            rows.add(new Object[]{id, next++, seq, c.indicatorId(), c.page(), c.quote(), c.reason(), c.valueText(), c.statementKind(),
                    c.period(), c.scope(), c.measurements(), c.ranges(), c.source(), c.checkState(), c.regions(), c.reviewNotes()});
        }
        db.batchUpdate("""
                INSERT INTO rnw_doc_analysis_candidate (analysis_id, ordinal, unit_seq, indicator_id, page, quote, reason, value_text,
                       statement_kind, period, scope, measurements, ranges, source, check_state, regions, review_notes)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?::jsonb, ?::jsonb)""", rows);
        db.update("""
                UPDATE rnw_doc_analysis SET calls = calls + ?, input_tokens = input_tokens + ?, output_tokens = output_tokens + ?,
                        automatic_failures = 0, next_retry_at = NULL, error_code = NULL, updated_at = now() WHERE id = ?""", calls, in, out, id);
    }

    public void finish(long id, UUID token, String status, String errorCode) {
        db.update("""
                UPDATE rnw_doc_analysis SET status = ?, phase = 'DONE', error_code = ?, finished_at = now(), lease_until = now(),
                       updated_at = now(), seen_at = NULL, automatic_failures = 0, next_retry_at = NULL
                 WHERE id = ? AND lease_token = ? AND lease_until > now() AND status = 'RUNNING'""", status, errorCode, id, token);
    }

    public int[] unitCounts(long id) {
        return db.queryForObject("""
                SELECT count(*) FILTER (WHERE status = 'WAIT'), count(*) FILTER (WHERE status IN ('DONE', 'NO_EVIDENCE')),
                       count(*) FILTER (WHERE status = 'FAILED') FROM rnw_doc_analysis_unit WHERE analysis_id = ?""",
                (rs, i) -> new int[]{rs.getInt(1), rs.getInt(2), rs.getInt(3)}, id);
    }

    public int candidateCount(long id) {
        return db.queryForObject("SELECT count(*) FROM rnw_doc_analysis_candidate WHERE analysis_id = ?", Integer.class, id);
    }

    /** 실패한 단위만 다시: 단위 · 쪽을 기다림으로 돌리고 실행을 다시 줄에 세운다 */
    public int retry(long id) {
        int n = db.update("UPDATE rnw_doc_analysis_unit SET status = 'WAIT', error_code = NULL WHERE analysis_id = ? AND status = 'FAILED'", id);
        db.update("UPDATE rnw_doc_analysis_page SET ai_state = 'WAIT', error_code = NULL WHERE analysis_id = ? AND ai_state = 'FAILED'", id);
        db.update("""
                UPDATE rnw_doc_analysis SET status = 'QUEUED', phase = CASE WHEN page_count IS NULL THEN 'INSPECT' ELSE 'AI' END,
                       error_code = NULL, attempts = attempts + 1, finished_at = NULL, lease_token = NULL, lease_until = NULL,
                       automatic_failures = 0, next_retry_at = NULL, seen_at = NULL,
                       updated_at = now() WHERE id = ?""", id);
        return n;
    }

    public List<Page> pages(long id) {
        return db.query("SELECT page, kind, chars, images, ai_state, ocr_state, error_code FROM rnw_doc_analysis_page WHERE analysis_id = ? ORDER BY page",
                (rs, i) -> new Page(rs.getInt(1), rs.getString(2), rs.getInt(3), rs.getInt(4), rs.getString(5), rs.getString(6), rs.getString(7)), id);
    }

    void resumeRevoked(long id) {
        var revoked = db.queryForList("""
                SELECT id FROM rnw_doc_analysis
                WHERE id = ? AND status = 'FAILED' AND error_code = 'DOCUMENT_ACCESS_REVOKED' FOR UPDATE
                """, Long.class, id);
        if (!revoked.isEmpty()) retry(id);
    }

    public List<Unit> units(long id) {
        return db.query("""
                SELECT seq, first_page, last_page, status, error_code, attempts, NULL::text AS facts, ms, finished_at::text AS finished_at
                  FROM rnw_doc_analysis_unit WHERE analysis_id = ? ORDER BY seq""", DocAnalysisRepository::unit, id);
    }

    public List<Candidate> candidates(long id) {
        return db.query(CANDIDATE_SELECT + " WHERE analysis_id = ? ORDER BY ordinal", DocAnalysisRepository::candidate, id);
    }

    Optional<Candidate> lockCandidate(long id, int ordinal) {
        return db.query(CANDIDATE_SELECT + " WHERE analysis_id = ? AND ordinal = ? FOR UPDATE",
                DocAnalysisRepository::candidate, id, ordinal).stream().findFirst();
    }

    private static final String CANDIDATE_SELECT = """
                SELECT ordinal, unit_seq, indicator_id, page, quote, reason, value_text, statement_kind, period, scope,
                       measurements::text, ranges::text, source, check_state, regions::text, ocr_reading, review_notes::text,
                       dismissed_at::text, approved_at::text FROM rnw_doc_analysis_candidate""";

    private static Candidate candidate(ResultSet rs, int i) throws SQLException {
        return new Candidate(rs.getInt(1), rs.getInt(2), rs.getLong(3), rs.getInt(4), rs.getString(5), rs.getString(6),
                rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11), rs.getString(12),
                rs.getString(13), rs.getString(14), rs.getString(15), rs.getString(16), rs.getString(17), rs.getString(18), rs.getString(19));
    }

    void markApproved(long id, int ordinal, long userId) {
        db.update("UPDATE rnw_doc_analysis_candidate SET approved_by = ?, approved_at = now() WHERE analysis_id = ? AND ordinal = ?",
                userId, id, ordinal);
    }

    /** 후보 빼기(userId) · 되살리기(null) */
    public int dismiss(long id, int ordinal, Long userId) {
        if (userId == null) {
            return db.update("UPDATE rnw_doc_analysis_candidate SET dismissed_at = NULL, dismissed_by = NULL WHERE analysis_id = ? AND ordinal = ?", id, ordinal);
        }
        return db.update("UPDATE rnw_doc_analysis_candidate SET dismissed_at = now(), dismissed_by = ? WHERE analysis_id = ? AND ordinal = ?", userId, id, ordinal);
    }

    public void seen(long id) {
        db.update("UPDATE rnw_doc_analysis a SET seen_at = now() WHERE a.id = ? AND a.finished_at IS NOT NULL"
                + " AND a.seen_at IS NULL AND NOT " + NOTIFICATION_BUSY, id);
    }

    // ── OCR 작업 ───────────────────────────────────────────

    public void enqueueOcr(long id, int page) {
        int n = db.update("INSERT INTO rnw_doc_ocr_job (analysis_id, page) VALUES (?, ?) ON CONFLICT DO NOTHING", id, page);
        if (n > 0) db.update("UPDATE rnw_doc_analysis_page SET ocr_state = 'QUEUED' WHERE analysis_id = ? AND page = ?", id, page);
    }

    /** 새 이미지 근거 분석의 재시도는 실패한 글자 읽기만 다시 큐에 넣는다. 예전 완료 결과는 보존한다. */
    public void retryFailedImageOcr(long id) {
        int n = db.update("UPDATE rnw_doc_ocr_job SET status='QUEUED',attempts=0,lease_token=NULL,lease_until=NULL,blocks=NULL,error_code=NULL,finished_at=NULL WHERE analysis_id=? AND status='FAILED'", id);
        if (n > 0) db.update("UPDATE rnw_doc_analysis_page SET ocr_state='QUEUED' WHERE analysis_id=? AND ocr_state='FAILED'", id);
    }

    /** 재공유 뒤 같은 분석을 명시적으로 요청했을 때만, 권한 회수로 끝난 OCR의 미승인 후보를 다시 대조한다. */
    public void resumeAccessRevokedOcr(long id) {
        tx.executeWithoutResult(st -> {
            var run = run(id).orElse(null);
            // 공유 해제·판 교체·담당 변경과 같은 잠금 순서로 현재 권한을 확인한다.
            if (run == null || !run.consultantRequested() || !authorized(run, true)) return;
            List<Integer> pages = db.query("""
                    UPDATE rnw_doc_ocr_job j
                       SET status = 'QUEUED', attempts = 0, lease_token = NULL, lease_until = NULL,
                           blocks = NULL, error_code = NULL, ms = NULL, finished_at = NULL
                     WHERE j.analysis_id = ? AND j.status = 'FAILED' AND j.error_code = 'DOCUMENT_ACCESS_REVOKED'
                       AND (EXISTS (SELECT 1 FROM rnw_doc_analysis_candidate c
                                    WHERE c.analysis_id = j.analysis_id AND c.page = j.page
                                      AND c.source = 'IMAGE' AND c.check_state = 'OCR_FAILED'
                                      AND c.approved_at IS NULL AND c.dismissed_at IS NULL)
                            OR EXISTS (SELECT 1 FROM rnw_doc_analysis a JOIN rnw_material_file f ON f.id=a.file_id
                                        WHERE a.id=j.analysis_id AND a.framework <> 'OCR'
                                          AND f.mime IN ('image/jpeg','image/png')
                                          AND NOT EXISTS (SELECT 1 FROM rnw_doc_analysis_candidate c WHERE c.analysis_id=a.id)))
                    RETURNING j.page""", (rs, i) -> rs.getInt(1), id);
            for (int page : pages) {
                db.update("""
                        UPDATE rnw_doc_analysis_page SET ocr_state = 'QUEUED'
                         WHERE analysis_id = ? AND page = ? AND ocr_state = 'FAILED'""", id, page);
                db.update("""
                        UPDATE rnw_doc_analysis_candidate SET check_state = 'IMAGE_ONLY'
                         WHERE analysis_id = ? AND page = ? AND source = 'IMAGE' AND check_state = 'OCR_FAILED'
                           AND approved_at IS NULL AND dismissed_at IS NULL""", id, page);
            }
        });
    }

    /** 마지막 임대까지 응답이 없으면 대기를 끝낸다. 작업 행 잠금을 쪽·후보 정리까지 유지해 늦은 완료와 엇갈리지 않게 한다. */
    public int expireOcrLeases() {
        return tx.execute(st -> {
            List<long[]> expired = db.query("""
                    UPDATE rnw_doc_ocr_job j
                       SET status = 'FAILED', error_code = 'OCR_LEASE_EXPIRED', lease_token = NULL,
                           lease_until = NULL, finished_at = now()
                     WHERE j.id IN (
                         SELECT q.id FROM rnw_doc_ocr_job q
                         JOIN rnw_doc_analysis a ON a.id = q.analysis_id JOIN rnw_material m ON m.id = a.material_id
                         WHERE q.status = 'RUNNING' AND q.lease_until < now() AND q.attempts >= ?
                           AND m.archived_at IS NULL
                         FOR UPDATE OF a, q SKIP LOCKED)
                    RETURNING j.analysis_id, j.page""",
                    (rs, i) -> new long[]{rs.getLong(1), rs.getInt(2)}, OCR_MAX_ATTEMPTS);
            for (long[] page : expired) {
                db.update("""
                        UPDATE rnw_doc_analysis_page SET ocr_state = 'FAILED'
                         WHERE analysis_id = ? AND page = ? AND ocr_state = 'QUEUED'""", page[0], (int) page[1]);
                db.update("""
                        UPDATE rnw_doc_analysis_candidate SET check_state = 'OCR_FAILED'
                         WHERE analysis_id = ? AND page = ? AND source = 'IMAGE' AND check_state = 'IMAGE_ONLY'""",
                        page[0], (int) page[1]);
                finishImageOcr(page[0], "FAILED", "OCR_LEASE_EXPIRED");
            }
            return expired.size();
        });
    }

    /** 기존 PDF 작업자·호출부의 기본값은 이미지 미지원이다. */
    public Optional<OcrJob> claimOcr(UUID lease, int leaseSeconds) {
        return claimOcr(lease, leaseSeconds, false);
    }

    public Optional<OcrJob> claimOcr(UUID lease, int leaseSeconds, boolean imagesSupported) {
        return db.query("""
                WITH claimed AS (
                UPDATE rnw_doc_ocr_job j SET status = 'RUNNING', lease_token = ?, lease_until = now() + make_interval(secs => ?),
                       attempts = attempts + 1
                 WHERE j.id = (SELECT q.id FROM rnw_doc_ocr_job q
                                 JOIN rnw_doc_analysis a ON a.id = q.analysis_id JOIN rnw_material m ON m.id = a.material_id
                                 JOIN rnw_material_file source ON source.id = a.file_id
                                WHERE (q.status = 'QUEUED' OR (q.status = 'RUNNING' AND q.lease_until < now())) AND q.attempts < ?
                                  AND m.archived_at IS NULL AND (? OR source.mime NOT IN ('image/jpeg','image/png'))
                                ORDER BY q.created_at LIMIT 1 FOR UPDATE OF a, q SKIP LOCKED)
                RETURNING j.id, j.analysis_id, j.page
                ), started AS (
                    UPDATE rnw_doc_analysis a SET status = 'RUNNING', started_at = coalesce(started_at, now()), updated_at = now()
                    FROM claimed WHERE a.id = claimed.analysis_id AND a.framework = 'OCR'
                )
                SELECT j.id, j.analysis_id, j.page, f.storage_path, a.file_sha256, f.mime
                  FROM claimed j JOIN rnw_doc_analysis a ON a.id = j.analysis_id JOIN rnw_material_file f ON f.id = a.file_id
                """, (rs, i) -> new OcrJob(rs.getLong(1), rs.getLong(2), rs.getInt(3), lease, rs.getString(4), rs.getString(5), rs.getString(6)),
                lease, leaseSeconds, OCR_MAX_ATTEMPTS, imagesSupported).stream().findFirst()
                .flatMap(job -> {
                    var allowed = run(job.analysisId()).filter(this::stillAuthorized);
                    if (allowed.isEmpty()) completeOcr(job.id(), lease, false, null, "DOCUMENT_ACCESS_REVOKED", null);
                    return allowed.map(a -> job);
                });
    }

    /** A GPU worker receives source bytes only for its current, unexpired job lease. */
    public record OcrSource(String storagePath, String mime) {
    }

    private record OcrSourceEntry(long analysisId, OcrSource source) {
    }

    public Optional<OcrSource> ocrSource(long jobId, UUID lease) {
        return db.query("""
                SELECT a.id, f.storage_path, f.mime FROM rnw_doc_ocr_job j
                JOIN rnw_doc_analysis a ON a.id=j.analysis_id JOIN rnw_material m ON m.id=a.material_id
                JOIN rnw_material_file f ON f.id=a.file_id
                WHERE j.id=? AND j.lease_token=? AND j.status='RUNNING' AND j.lease_until>clock_timestamp()
                  AND m.archived_at IS NULL
                """, (rs, n) -> new OcrSourceEntry(rs.getLong(1), new OcrSource(rs.getString(2), rs.getString(3))), jobId, lease)
                .stream().findFirst().flatMap(entry -> run(entry.analysisId()).filter(this::stillAuthorized).map(a -> entry.source()));
    }

    /** OCR 결과 저장. 임대가 맞을 때만(늦게 온 결과는 버린다). @return 저장한 작업의 실행 번호 · 쪽 */
    public Optional<long[]> completeOcr(long jobId, UUID lease, boolean ok, String blocksJson, String errorCode, Integer ms) {
        return tx.execute(st -> {
            var run = db.query("SELECT analysis_id FROM rnw_doc_ocr_job WHERE id = ? AND lease_token = ? AND status = 'RUNNING'",
                    (rs, i) -> rs.getLong(1), jobId, lease).stream().findFirst().flatMap(this::run);
            if (run.isEmpty()) return Optional.empty();
            boolean allowed = authorized(run.get(), true);
            boolean accepted = ok && allowed;
            // 이미지 문서 숨김은 분석 행을 먼저 잠근다. 완료도 같은 순서로 잠가 결과를 되살리지 않는다.
            db.query("""
                    SELECT a.id FROM rnw_doc_ocr_job j JOIN rnw_doc_analysis a ON a.id = j.analysis_id
                    JOIN rnw_material_file source ON source.id = a.file_id
                     WHERE j.id = ? AND j.lease_token = ?
                       AND (a.framework = 'OCR' OR source.mime IN ('image/jpeg','image/png')) FOR UPDATE OF a
                    """, (rs, i) -> rs.getLong(1), jobId, lease);
            String state = accepted ? "DONE" : "FAILED";
            String savedError = allowed ? errorCode : "DOCUMENT_ACCESS_REVOKED";
            var saved = db.query("""
                    UPDATE rnw_doc_ocr_job j SET status = ?, blocks = ?::jsonb, error_code = ?, ms = ?,
                           finished_at = now(), lease_until = now()
                      FROM rnw_doc_analysis a JOIN rnw_material m ON m.id = a.material_id
                      JOIN rnw_material_file source ON source.id = a.file_id
                     WHERE j.id = ? AND j.lease_token = ? AND j.status = 'RUNNING' AND a.id = j.analysis_id
                       AND ((a.framework <> 'OCR' AND source.mime NOT IN ('image/jpeg','image/png'))
                            OR (j.lease_until > clock_timestamp() AND m.archived_at IS NULL))
                    RETURNING j.analysis_id, j.page,
                              CASE WHEN jsonb_typeof(j.blocks) = 'array' THEN jsonb_array_length(j.blocks) ELSE 0 END
                    """, (rs, i) -> new long[]{rs.getLong(1), rs.getInt(2), rs.getInt(3)}, state,
                    accepted ? blocksJson : null, savedError, ms, jobId, lease).stream().findFirst();
            saved.ifPresent(x -> {
                db.update("UPDATE rnw_doc_analysis_page SET ocr_state = ? WHERE analysis_id = ? AND page = ?", state, x[0], (int) x[1]);
                if (!allowed) failPendingOcrChecksInTransaction(x[0], (int) x[1]);
                finishImageOcr(x[0], !accepted ? "FAILED" : x[2] > 0 ? "SUCCEEDED" : "NO_EVIDENCE", savedError);
            });
            return allowed ? saved : Optional.empty();
        });
    }

    void saveOcrChecks(Run run, int page, OcrResult expected, Runnable save) {
        tx.executeWithoutResult(st -> {
            boolean allowed = authorized(run, true);
            // 재큐잉·새 임대의 결과로 바뀌었으면 이전 원문으로 대조한 콜백은 저장하지 않는다.
            var done = db.queryForList("""
                    SELECT id FROM rnw_doc_ocr_job
                     WHERE analysis_id = ? AND page = ? AND status = 'DONE'
                       AND lease_token IS NOT DISTINCT FROM ? AND blocks = ?::jsonb FOR UPDATE
                    """, Long.class, run.id(), page, expected.lease(), expected.blocks());
            if (done.isEmpty()) return;
            if (allowed) save.run();
            else failPendingOcrChecksInTransaction(run.id(), page);
        });
    }

    /** 실패한 OCR의 대기 후보만 실패로 바꾼다. 옛 콜백이 재큐잉·실행 중인 새 작업을 덮지 않게 작업 행을 잠근다. */
    void failTerminalOcrChecks(long id, int page) {
        tx.executeWithoutResult(st -> {
            var failed = db.queryForList("SELECT id FROM rnw_doc_ocr_job WHERE analysis_id = ? AND page = ? AND status = 'FAILED' FOR UPDATE",
                    Long.class, id, page);
            if (failed.isEmpty()) return;
            db.update("""
                    UPDATE rnw_doc_analysis_candidate SET check_state = 'OCR_FAILED'
                     WHERE analysis_id = ? AND page = ? AND source = 'IMAGE' AND check_state = 'IMAGE_ONLY'
                       AND approved_at IS NULL AND dismissed_at IS NULL""", id, page);
        });
    }

    void failPendingOcrChecks(long id, int page) {
        tx.executeWithoutResult(st -> failPendingOcrChecksInTransaction(id, page));
    }

    /** completeOcr/saveOcrChecks가 이미 잠근 행은 같은 트랜잭션에서 정리한다. */
    private void failPendingOcrChecksInTransaction(long id, int page) {
        // 글자 인식 저장 뒤 원문 대조 전에 권한을 잃어도, 명시 재요청이 같은 OCR을 복구할 수 있게 남긴다.
        int revoked = db.update("""
                UPDATE rnw_doc_ocr_job j
                   SET status = 'FAILED', error_code = 'DOCUMENT_ACCESS_REVOKED', blocks = NULL,
                       lease_token = NULL, lease_until = NULL, finished_at = now()
                 WHERE j.analysis_id = ? AND j.page = ? AND j.status = 'DONE'
                   AND EXISTS (SELECT 1 FROM rnw_doc_analysis_candidate c
                                WHERE c.analysis_id = j.analysis_id AND c.page = j.page
                                  AND c.source = 'IMAGE' AND c.check_state = 'IMAGE_ONLY'
                                  AND c.approved_at IS NULL AND c.dismissed_at IS NULL)
                """, id, page);
        if (revoked > 0) db.update("UPDATE rnw_doc_analysis_page SET ocr_state = 'FAILED' WHERE analysis_id = ? AND page = ?", id, page);
        db.update("""
                UPDATE rnw_doc_analysis_candidate SET check_state = 'OCR_FAILED'
                 WHERE analysis_id = ? AND page = ? AND source = 'IMAGE' AND check_state = 'IMAGE_ONLY'
                   AND approved_at IS NULL AND dismissed_at IS NULL
                   AND EXISTS (SELECT 1 FROM rnw_doc_ocr_job j
                                WHERE j.analysis_id = rnw_doc_analysis_candidate.analysis_id
                                  AND j.page = rnw_doc_analysis_candidate.page
                                  AND j.status = 'FAILED' AND j.error_code = 'DOCUMENT_ACCESS_REVOKED')""", id, page);
    }

    private void finishImageOcr(long id, String status, String error) {
        int changed = db.update("""
                UPDATE rnw_doc_analysis SET status = ?, phase = 'DONE', finished_at = now(), updated_at = now(), error_code = ?
                 WHERE id = ? AND framework = 'OCR'""", status, error, id);
        if (changed != 0) db.update("UPDATE rnw_doc_analysis_page SET ai_state = ?, error_code = ? WHERE analysis_id = ? AND page = 1",
                "FAILED".equals(status) ? "FAILED" : "DONE", error, id);
    }

    public void retryImageOcr(long id) {
        db.query("SELECT id FROM rnw_doc_analysis WHERE id = ? FOR UPDATE", (rs, i) -> rs.getLong(1), id);
        int changed = db.update("""
                UPDATE rnw_doc_ocr_job SET status = 'QUEUED', attempts = 0, error_code = NULL, finished_at = NULL,
                       lease_token = NULL, lease_until = NULL
                 WHERE analysis_id = ? AND page = 1 AND status = 'FAILED'""", id);
        if (changed == 0) return;
        db.update("""
                UPDATE rnw_doc_analysis SET status = 'QUEUED', phase = 'INSPECT', error_code = NULL, attempts = attempts + 1,
                       started_at = NULL, finished_at = NULL, seen_at = NULL, updated_at = now() WHERE id = ?""", id);
        db.update("""
                UPDATE rnw_doc_analysis_page SET ai_state = 'WAIT', ocr_state = 'QUEUED', error_code = NULL
                 WHERE analysis_id = ? AND page = 1""", id);
    }

    /** 글자 인식은 끝났는데 그 쪽 그림 후보가 아직 '대조 전'인 쪽(대조할 때 분석 서비스가 잠시 꺼져 있었던 경우) */
    public Optional<long[]> staleOcrPage() {
        return db.query("""
                SELECT j.analysis_id, j.page FROM rnw_doc_ocr_job j
                  JOIN rnw_doc_analysis a ON a.id = j.analysis_id JOIN rnw_material m ON m.id = a.material_id
                 WHERE j.status = 'DONE' AND j.blocks IS NOT NULL AND j.finished_at < now() - interval '30 seconds'
                   AND m.archived_at IS NULL
                   AND EXISTS (SELECT 1 FROM rnw_doc_analysis_candidate c WHERE c.analysis_id = j.analysis_id AND c.page = j.page
                                  AND c.source = 'IMAGE' AND c.check_state = 'IMAGE_ONLY' AND c.dismissed_at IS NULL)
                 ORDER BY j.finished_at LIMIT 1""", (rs, i) -> new long[]{rs.getLong(1), rs.getInt(2)}).stream().findFirst();
    }

    public Optional<String> ocrBlocks(long id, int page) {
        return ocrResult(id, page).map(OcrResult::blocks);
    }

    public Optional<OcrResult> ocrResult(long id, int page) {
        return db.query("SELECT lease_token, blocks::text FROM rnw_doc_ocr_job WHERE analysis_id = ? AND page = ? AND status = 'DONE' AND blocks IS NOT NULL",
                (rs, i) -> new OcrResult(rs.getObject(1, UUID.class), rs.getString(2)), id, page).stream().findFirst();
    }

    public int updateCheck(long id, int ordinal, String checkState, String regions, String ocrReading, String reviewNotes) {
        return db.update("""
                UPDATE rnw_doc_analysis_candidate SET check_state = ?, regions = coalesce(?::jsonb, regions), ocr_reading = ?,
                       review_notes = coalesce(?::jsonb, review_notes) WHERE analysis_id = ? AND ordinal = ?
                       AND source = 'IMAGE' AND check_state = 'IMAGE_ONLY' AND approved_at IS NULL AND dismissed_at IS NULL""",
                checkState, regions, ocrReading, reviewNotes, id, ordinal);
    }

    /** 글자 인식 원문으로 다시 대조해 통과한 후보: 원문에서 되살린 인용 · 측정값 · 범위 · 기간 · 대상으로 바꾼다(순번은 그대로) */
    public void updateVerified(long id, int ordinal, String quote, String measurements, String ranges, String period, String scope,
                               String statementKind) {
        db.update("""
                UPDATE rnw_doc_analysis_candidate SET quote = coalesce(?, quote), measurements = coalesce(?::jsonb, measurements),
                       ranges = coalesce(?::jsonb, ranges), period = ?, scope = ?, statement_kind = coalesce(?, statement_kind)
                 WHERE analysis_id = ? AND ordinal = ? AND check_state = 'OCR_MATCHED'
                   AND approved_at IS NULL AND dismissed_at IS NULL""", quote, measurements, ranges, period, scope, statementKind, id, ordinal);
    }

    /** 항목 정의 원문(팀과 같이 요구자료 + 요약을 묶는다) */
    public Map<Long, String[]> indicatorTexts(List<Long> ids) {
        Map<Long, String[]> out = new java.util.HashMap<>();
        if (ids.isEmpty()) return out;
        db.query("SELECT id, framework_code, required_data, summary FROM indicator WHERE id = ANY(?)", rs -> {
            out.put(rs.getLong(1), new String[]{rs.getString(2), rs.getString(3), rs.getString(4)});
        }, (Object) ids.toArray(new Long[0]));
        return out;
    }

    /** 목록(왼쪽 메뉴 '작업' · 문서별 지난 분석)용 개수. 실행마다 후보 원문 · 쪽 목록을 다시 읽지 않게 한 번에 센다.
     *  확인 필요는 DocAnalysisViews.needsCheck 와 같은 상태(OCR_MISMATCH · OCR_FAILED)다 */
    public record Counts(int done, int failed, int live, int check, int image, int ocrPending) {
    }

    public java.util.Map<Long, Counts> counts(List<Long> ids) {
        if (ids.isEmpty()) return java.util.Map.of();
        String in = String.join(", ", java.util.Collections.nCopies(ids.size(), "?"));
        java.util.Map<Long, Counts> out = new java.util.HashMap<>();
        db.query("""
                SELECT a.id,
                       (SELECT count(*) FROM rnw_doc_analysis_page p WHERE p.analysis_id = a.id AND p.ai_state <> 'WAIT') AS done,
                       (SELECT count(*) FROM rnw_doc_analysis_page p WHERE p.analysis_id = a.id AND p.ai_state = 'FAILED') AS failed,
                       (SELECT count(*) FROM rnw_doc_analysis_candidate c WHERE c.analysis_id = a.id AND c.dismissed_at IS NULL) AS live,
                       (SELECT count(*) FROM rnw_doc_analysis_candidate c WHERE c.analysis_id = a.id AND c.dismissed_at IS NULL
                           AND c.check_state IN ('OCR_MISMATCH', 'OCR_FAILED')) AS chk,
                       (SELECT count(*) FROM rnw_doc_analysis_candidate c WHERE c.analysis_id = a.id AND c.dismissed_at IS NULL
                           AND c.check_state = 'IMAGE_ONLY') AS img,
                       (SELECT count(*) FROM rnw_doc_ocr_job j WHERE j.analysis_id = a.id AND j.status IN ('QUEUED', 'RUNNING')) AS ocr
                  FROM rnw_doc_analysis a WHERE a.id IN (""" + in + ")",
                rs -> {
                    out.put(rs.getLong("id"), new Counts(rs.getInt("done"), rs.getInt("failed"), rs.getInt("live"), rs.getInt("chk"),
                            rs.getInt("img"), rs.getInt("ocr")));
                }, ids.toArray());
        return out;
    }

    public int pendingOcr(long id) {
        return db.queryForObject("SELECT count(*) FROM rnw_doc_ocr_job WHERE analysis_id = ? AND status IN ('QUEUED', 'RUNNING')", Integer.class, id);
    }

    static Long[] longs(Array a) throws SQLException {
        return a == null ? new Long[0] : (Long[]) a.getArray();
    }
}
