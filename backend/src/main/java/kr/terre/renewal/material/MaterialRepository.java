package kr.terre.renewal.material;

import kr.terre.renewal.material.MaterialViews.ConsultantProject;
import kr.terre.renewal.material.MaterialViews.FileRow;
import kr.terre.renewal.material.MaterialViews.MaterialSummary;
import kr.terre.renewal.material.MaterialViews.ReviewCounts;
import kr.terre.renewal.material.MaterialViews.RevisionRow;
import kr.terre.renewal.material.MaterialViews.SurveyRow;
import kr.terre.renewal.material.MaterialViews.SurveyRowRequest;
import kr.terre.renewal.material.MaterialViews.ValueRow;
import kr.terre.renewal.material.extract.ExtractedValue;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 사업장 자료 저장소 */
@Repository("renewalMaterialRepository")
public class MaterialRepository {

    /** 권한을 따질 때 쓰는 자료의 기본 정보 */
    public record MaterialHead(long id, long orgId, long siteId, String kind, Long currentRevisionId, boolean archived) {
    }

    public record RevisionHead(long id, long materialId, int revisionNo, Integer reportYear, Integer surveyRound, String surveyScope,
                               String referenceDate, String status, String extractMessage, String mappingVersion, String extractNotes) {
    }

    public record StoredFile(long id, long revisionId, String role, String fileName, String mime, long sizeBytes, String sha256, String storagePath,
                             long materialId, long orgId, String kind) {
    }

    public record ClaimedUpload(UUID token, String fileName, String extension, long sizeBytes, String storagePath, String sha256) {
    }

    public record StoredValue(long id, long revisionId, String extractedText, Long sourceFileId, String sourceSheet, String sourceCell,
                              long materialId, long orgId, String kind) {
    }

    private static final String SUMMARY = """
            SELECT m.id, m.site_id, s.name AS site_name, m.org_id, o.name AS org_name, m.kind, m.title, r.revision_no, r.report_year, r.survey_round, r.survey_scope,
                   r.reference_date::text AS reference_date, r.status, r.extract_message, r.mapping_version, m.created_at::text AS created_at,
                   (SELECT count(*) FROM rnw_material_file f WHERE f.revision_id = r.id) AS file_count,
                   (SELECT coalesce(sum(f.size_bytes), 0) FROM rnw_material_file f WHERE f.revision_id = r.id) AS size_bytes,
                   (SELECT count(*) FROM rnw_material_value v WHERE v.revision_id = r.id) AS v_total,
                   (SELECT count(*) FROM rnw_material_value v WHERE v.revision_id = r.id AND v.review_state = 'UNREVIEWED') AS v_unreviewed,
                   (SELECT count(*) FROM rnw_material_value v WHERE v.revision_id = r.id AND v.review_state = 'CONFIRMED') AS v_confirmed,
                   (SELECT count(*) FROM rnw_material_value v WHERE v.revision_id = r.id AND v.review_state = 'CORRECTED') AS v_corrected,
                   (SELECT count(*) FROM rnw_material_value v WHERE v.revision_id = r.id AND v.review_state = 'EXCLUDED') AS v_excluded,
                   (SELECT count(*) FROM rnw_material_survey_row x WHERE x.revision_id = r.id) AS survey_rows
            FROM rnw_material m
            JOIN rnw_material_revision r ON r.id = m.current_revision_id
            JOIN site s ON s.id = m.site_id
            JOIN organization o ON o.id = m.org_id
            WHERE m.archived_at IS NULL""";
    private static final String SUMMARY_ORDER = " ORDER BY coalesce(r.reference_date, make_date(r.report_year, 1, 1)) DESC NULLS LAST, m.id DESC";

    // 담당자·기업·읍면동이 맞는 프로젝트에 공유한 현재 판만 열 수 있다.
    private static final String CONSULTANT_DOCUMENT = """
            FROM rnw_material m
            JOIN rnw_material_revision r ON r.id = m.current_revision_id AND r.material_id = m.id
            JOIN site s ON s.id = m.site_id AND s.org_id = m.org_id AND s.deleted_at IS NULL
            JOIN customer_project p ON p.id = r.consultant_project_id
                                    AND p.org_id = s.org_id AND p.region_code = s.region_code
            JOIN organization o ON o.id = p.org_id AND o.contract_status = 'ACTIVE'
            JOIN member c ON c.id = p.created_by AND c.role = 'CONSULTANT' AND c.status = 'ACTIVE'
            WHERE m.kind = 'DOCUMENT' AND m.archived_at IS NULL AND c.id = ?
            """;

    private final JdbcTemplate db;

    public MaterialRepository(JdbcTemplate db) {
        this.db = db;
    }

    public Optional<MaterialHead> consultantDocument(long userId, long id) {
        return consultantDocument(userId, id, null, false);
    }

    public Optional<MaterialHead> consultantDocument(long userId, long id, long projectId) {
        return consultantDocument(userId, id, projectId, false);
    }

    /** 요청·결과 저장까지 공유 해제·새 판 전환·담당 변경과 순서를 맞춘다. */
    public Optional<MaterialHead> lockConsultantDocument(long userId, long id, Long projectId) {
        return consultantDocument(userId, id, projectId, true);
    }

    private Optional<MaterialHead> consultantDocument(long userId, long id, Long projectId, boolean lock) {
        return db.query("""
                SELECT m.id, m.org_id, m.site_id, m.kind, m.current_revision_id, false AS archived
                """ + CONSULTANT_DOCUMENT + " AND m.id = ? AND (?::bigint IS NULL OR p.id = ?)"
                + (lock ? " FOR SHARE OF m, r, s, p, o, c" : ""),
                MaterialRepository::head, userId, id, projectId, projectId).stream().findFirst();
    }

    public boolean canReadApprovedEvidence(long userId, long orgId, long siteId, long indicatorId, long uploadId,
                                           OffsetDateTime evidenceUpdatedAt) {
        // 승인과 근거를 같은 트랜잭션에서 기록한다. 이후 직접 수정한 값과 과거 내보내기는 승인 권한을 승계하지 않는다.
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1
                """ + CONSULTANT_DOCUMENT + """
                AND m.org_id = ? AND m.site_id = ?
                AND EXISTS (
                    SELECT 1 FROM rnw_material_file f
                    JOIN upload u ON u.id = f.upload_id AND u.org_id = m.org_id
                    JOIN rnw_evidence_source src ON src.material_file_id = f.id AND src.upload_id = u.id
                    JOIN evidence e ON e.org_id = src.org_id AND e.site_id = src.site_key
                        AND e.indicator_id = src.indicator_id AND e.upload_id = src.upload_id AND e.origin_key = 'manual'
                    JOIN rnw_doc_analysis a ON a.file_id = f.id AND a.material_id = m.id
                        AND a.org_id = e.org_id AND a.site_id = e.site_id AND a.consultant_project_id = p.id
                    JOIN rnw_doc_analysis_candidate approved ON approved.analysis_id = a.id
                        AND approved.indicator_id = e.indicator_id AND approved.approved_by = a.requested_by
                        AND approved.approved_at = e.updated_at
                    WHERE f.revision_id = r.id AND f.role = 'ORIGINAL' AND f.mime IN ('application/pdf','image/png','image/jpeg')
                        AND src.org_id = m.org_id AND src.site_key = m.site_id AND src.indicator_id = ?
                        AND src.upload_id = ? AND e.updated_at = ?
                ))
                """, Boolean.class, userId, orgId, siteId, indicatorId, uploadId, evidenceUpdatedAt));
    }

    public List<MaterialHead> consultantDocumentsAtSite(long userId, long siteId) {
        return db.query("""
                SELECT m.id, m.org_id, m.site_id, m.kind, m.current_revision_id, false AS archived
                """ + CONSULTANT_DOCUMENT + " AND m.site_id = ?", MaterialRepository::head, userId, siteId);
    }

    public List<MaterialSummary> consultantDocuments(long userId, Long siteId, Long projectId) {
        return db.query(SUMMARY + " AND m.id IN (SELECT m.id " + CONSULTANT_DOCUMENT + """
                 AND (?::bigint IS NULL OR m.site_id = ?) AND (?::bigint IS NULL OR p.id = ?))
                """ + SUMMARY_ORDER, MaterialRepository::summary, userId, siteId, siteId, projectId, projectId);
    }

    public List<ConsultantProject> shareableProjects(long orgId, long siteId) {
        return db.query("""
                SELECT p.id, r.full_name, p.start_month, c.name
                FROM site s
                JOIN customer_project p ON p.org_id = s.org_id AND p.region_code = s.region_code
                JOIN admin_region r ON r.code = p.region_code
                JOIN organization o ON o.id = p.org_id AND o.contract_status = 'ACTIVE'
                JOIN member c ON c.id = p.created_by AND c.role = 'CONSULTANT' AND c.status = 'ACTIVE'
                WHERE s.org_id = ? AND s.id = ? AND s.deleted_at IS NULL
                ORDER BY p.start_month DESC, p.id DESC
                """, (rs, i) -> new ConsultantProject(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)), orgId, siteId);
    }

    public Long consultantProject(long revisionId) {
        return db.queryForObject("SELECT consultant_project_id FROM rnw_material_revision WHERE id = ?", Long.class, revisionId);
    }

    public void shareWithConsultant(long revisionId, Long projectId) {
        db.update("UPDATE rnw_material_revision SET consultant_project_id = ? WHERE id = ?", projectId, revisionId);
    }

    public long insertMaterial(long orgId, long siteId, String kind, long userId) {
        return required(db.queryForObject("INSERT INTO rnw_material(org_id, site_id, kind, created_by) VALUES (?, ?, ?, ?) RETURNING id", Long.class, orgId, siteId, kind, userId));
    }

    public Optional<MaterialHead> head(long id) {
        return db.query("SELECT id, org_id, site_id, kind, current_revision_id, archived_at IS NOT NULL AS archived FROM rnw_material WHERE id = ?", MaterialRepository::head, id).stream().findFirst();
    }

    /** 재업로드 · 수정을 차례로 처리한다 */
    public Optional<MaterialHead> lockHead(long id) {
        return db.query("SELECT id, org_id, site_id, kind, current_revision_id, archived_at IS NOT NULL AS archived FROM rnw_material WHERE id = ? FOR UPDATE", MaterialRepository::head, id).stream().findFirst();
    }

    private static MaterialHead head(ResultSet rs, int i) throws SQLException {
        return new MaterialHead(rs.getLong("id"), rs.getLong("org_id"), rs.getLong("site_id"), rs.getString("kind"), rs.getObject("current_revision_id", Long.class), rs.getBoolean("archived"));
    }

    public int nextRevisionNo(long materialId) {
        return required(db.queryForObject("SELECT coalesce(max(revision_no), 0) + 1 FROM rnw_material_revision WHERE material_id = ?", Long.class, materialId)).intValue();
    }

    public long insertRevision(long materialId, int revisionNo, Integer reportYear, Integer surveyRound, String surveyScope, LocalDate referenceDate, String status, long userId) {
        return required(db.queryForObject("""
                INSERT INTO rnw_material_revision(material_id, revision_no, report_year, survey_round, survey_scope, reference_date, status, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""", Long.class,
                materialId, revisionNo, reportYear, surveyRound, surveyScope, referenceDate == null ? null : Date.valueOf(referenceDate), status, userId));
    }

    public void recordExtract(long revisionId, String status, String message, String mappingVersion, String notes) {
        db.update("UPDATE rnw_material_revision SET status = ?, extract_message = ?, mapping_version = ?, extract_notes = ? WHERE id = ?", status, message, mappingVersion, notes, revisionId);
    }

    public void setCurrent(long materialId, long revisionId) {
        db.update("UPDATE rnw_material SET current_revision_id = ? WHERE id = ?", revisionId, materialId);
    }

    public void updateReference(long revisionId, Integer reportYear, Integer surveyRound, String surveyScope, LocalDate referenceDate) {
        db.update("UPDATE rnw_material_revision SET report_year = ?, survey_round = ?, survey_scope = ?, reference_date = ? WHERE id = ?",
                reportYear, surveyRound, surveyScope, referenceDate == null ? null : Date.valueOf(referenceDate), revisionId);
    }

    public void archive(long id) {
        db.update("UPDATE rnw_material SET archived_at = now() WHERE id = ? AND archived_at IS NULL", id);
    }

    /** 숨긴 자료의 AI 분석: 진행 중이면 멈춘다(임대를 지워 작업자가 더 쓰지 않는다) */
    public void stopAnalyses(long materialId) {
        db.update("""
                UPDATE rnw_doc_analysis SET status = 'FAILED', phase = 'DONE', error_code = 'MATERIAL_HIDDEN', lease_token = NULL,
                       lease_until = now(), finished_at = coalesce(finished_at, now()), updated_at = now()
                 WHERE material_id = ? AND status IN ('QUEUED', 'RUNNING')""", materialId);
        // 분석이 끝났어도 뒤따르는 글자 인식이 남아 있을 수 있다(작업자가 더 가져가지 않게 닫는다)
        db.update("""
                UPDATE rnw_doc_ocr_job SET status = 'FAILED', error_code = 'MATERIAL_HIDDEN', lease_token = NULL, lease_until = now(),
                       finished_at = now()
                 WHERE status IN ('QUEUED', 'RUNNING') AND analysis_id IN (SELECT id FROM rnw_doc_analysis WHERE material_id = ?)""", materialId);
    }

    /** 지운 문서 파일의 업로드 기록(사용량 계산에 들어간다)을 지운다. 다른 자료가 같은 위치를 쓰면 남긴다 */
    public void deleteUploadRecords(List<String> paths) {
        for (String p : paths) db.update("DELETE FROM rnw_material_upload WHERE storage_path = ?", p);
    }

    // ── 문서 제목 ────────────────────────────────────────────

    /** 같은 사업장 문서 제목을 동시에 정하지 않게 이 트랜잭션 동안 사업장 단위로 잠근다 */
    public void lockSiteTitles(long siteId) {
        db.query("SELECT pg_advisory_xact_lock(hashtext('rnw_material_title'), ?)", rs -> null, (int) siteId);
    }

    /** 같은 사업장의 숨기지 않은 일반 문서 중 같은 제목(앞뒤 빈칸 · 대소문자 무시)이 있는지 */
    public boolean titleTaken(long siteId, String title, long exceptId) {
        Integer n = db.queryForObject("""
                SELECT count(*) FROM rnw_material WHERE site_id = ? AND kind = 'DOCUMENT' AND archived_at IS NULL AND id <> ?
                   AND lower(btrim(title)) = lower(btrim(?))""", Integer.class, siteId, exceptId, title);
        return n != null && n > 0;
    }

    public void setTitle(long id, String title) {
        db.update("UPDATE rnw_material SET title = ? WHERE id = ?", title, id);
    }

    // ── 문서 완전 삭제 ────────────────────────────────────────

    /** 이 자료의 파일을 출처로 둔 근거(보고서 항목) 수 */
    public int evidenceUses(long materialId) {
        Integer n = db.queryForObject("""
                SELECT count(*) FROM (
                  SELECT e.org_id,e.indicator_id,coalesce(e.site_id,0) AS site_key FROM evidence e
                   WHERE e.upload_id IN (SELECT f.upload_id FROM rnw_material_file f JOIN rnw_material_revision r ON r.id=f.revision_id WHERE r.material_id=?)
                  UNION
                  SELECT s.org_id,s.indicator_id,s.site_key FROM rnw_evidence_source s
                   JOIN evidence e ON e.org_id=s.org_id AND e.indicator_id=s.indicator_id
                     AND coalesce(e.site_id,0)=s.site_key AND e.upload_id=s.upload_id
                   WHERE s.material_file_id IN (SELECT f.id FROM rnw_material_file f JOIN rnw_material_revision r ON r.id=f.revision_id WHERE r.material_id=?)
                ) used_sources
                """,Integer.class,materialId,materialId);
        return n == null ? 0 : n;
    }

    /** 이 자료의 모든 판에 있는 파일 저장 위치(같은 위치가 여러 판에 있을 수 있다) */
    public List<String> storagePaths(long materialId) {
        return db.queryForList("""
                SELECT DISTINCT f.storage_path FROM rnw_material_file f JOIN rnw_material_revision r ON r.id = f.revision_id
                 WHERE r.material_id = ?""", String.class, materialId);
    }

    /** 자료와 그 AI 분석(쪽 · 단위 · 후보 · 글자 인식 작업은 함께 지워진다), 판 · 파일 · 값을 지운다. 지운 분석 수 */
    public int deleteMaterial(long materialId) {
        int runs = db.update("DELETE FROM rnw_doc_analysis WHERE material_id = ?", materialId);
        db.update("UPDATE rnw_material SET current_revision_id = NULL WHERE id = ?", materialId);
        db.update("DELETE FROM rnw_material WHERE id = ?", materialId);
        return runs;
    }

    /** 지운 뒤에도 다른 자료 파일이 이 저장 위치를 쓰는지 */
    public boolean storagePathUsed(String path) {
        Integer n = db.queryForObject("SELECT (SELECT count(*) FROM rnw_material_file WHERE storage_path = ?) + (SELECT count(*) FROM upload WHERE storage_path = ?)", Integer.class, path, path);
        return n != null && n > 0;
    }

    public Optional<RevisionHead> revision(long id) {
        return db.query("""
                SELECT id, material_id, revision_no, report_year, survey_round, survey_scope, reference_date::text AS reference_date, status,
                       extract_message, mapping_version, extract_notes FROM rnw_material_revision WHERE id = ?""",
                (rs, i) -> new RevisionHead(rs.getLong("id"), rs.getLong("material_id"), rs.getInt("revision_no"), rs.getObject("report_year", Integer.class),
                        rs.getObject("survey_round", Integer.class), rs.getString("survey_scope"), rs.getString("reference_date"), rs.getString("status"),
                        rs.getString("extract_message"), rs.getString("mapping_version"), rs.getString("extract_notes")), id).stream().findFirst();
    }

    public List<RevisionRow> revisions(long materialId, Long currentRevisionId) {
        return db.query("""
                SELECT r.id, r.revision_no, r.status, r.extract_message, r.created_at::text AS created_at,
                       (SELECT count(*) FROM rnw_material_file f WHERE f.revision_id = r.id) AS file_count
                FROM rnw_material_revision r WHERE r.material_id = ? ORDER BY r.revision_no DESC""",
                (rs, i) -> new RevisionRow(rs.getLong("id"), rs.getInt("revision_no"), rs.getString("status"), rs.getString("extract_message"),
                        currentRevisionId != null && currentRevisionId == rs.getLong("id"), rs.getString("created_at"), rs.getInt("file_count")), materialId);
    }

    /** 나눠 올리기를 마친 파일을 자료로 가져온다. 이 기업 것이고 아직 쓰지 않은 것만 된다. 트랜잭션이 실패하면 표시도 되돌아가 다시 쓸 수 있다 */
    public List<ClaimedUpload> claimUploads(long orgId, List<UUID> tokens) {
        List<ClaimedUpload> claimed = new ArrayList<>();
        for (UUID token : tokens) {
            db.query("""
                    SELECT token, file_name, extension, size_bytes, storage_path, sha256 FROM rnw_material_upload
                    WHERE token = ? AND org_id = ? AND status = 'COMPLETED' FOR UPDATE""",
                    (rs, i) -> new ClaimedUpload(rs.getObject("token", UUID.class), rs.getString("file_name"), rs.getString("extension"),
                            rs.getLong("size_bytes"), rs.getString("storage_path"), rs.getString("sha256")), token, orgId).stream().findFirst().ifPresent(claimed::add);
        }
        for (ClaimedUpload c : claimed) db.update("UPDATE rnw_material_upload SET status = 'USED', updated_at = now() WHERE token = ?", c.token());
        return claimed;
    }

    public long insertFile(long revisionId, String role, String fileName, String mime, long sizeBytes, String sha256, String storagePath) {
        return required(db.queryForObject("""
                INSERT INTO rnw_material_file(revision_id, role, file_name, mime, size_bytes, sha256, storage_path)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id""", Long.class, revisionId, role, fileName, mime, sizeBytes, sha256, storagePath));
    }

    public List<FileRow> files(long revisionId) {
        return db.query("SELECT id, role, file_name, mime, size_bytes, sha256, upload_id FROM rnw_material_file WHERE revision_id = ? ORDER BY role, file_name, id",
                (rs, i) -> new FileRow(rs.getLong("id"), rs.getString("role"), rs.getString("file_name"), rs.getString("mime"), rs.getLong("size_bytes"), rs.getString("sha256"), rs.getObject("upload_id", Long.class)), revisionId);
    }

    public List<StoredFile> storedFiles(long revisionId) {
        return db.query(STORED_FILE + " WHERE f.revision_id = ? ORDER BY f.id", MaterialRepository::storedFile, revisionId);
    }

    public Optional<StoredFile> storedFile(long fileId) {
        return db.query(STORED_FILE + " WHERE f.id = ?", MaterialRepository::storedFile, fileId).stream().findFirst();
    }

    private static final String STORED_FILE = """
            SELECT f.id, f.revision_id, f.role, f.file_name, f.mime, f.size_bytes, f.sha256, f.storage_path, r.material_id, m.org_id, m.kind
            FROM rnw_material_file f JOIN rnw_material_revision r ON r.id = f.revision_id JOIN rnw_material m ON m.id = r.material_id""";

    private static StoredFile storedFile(ResultSet rs, int i) throws SQLException {
        return new StoredFile(rs.getLong("id"), rs.getLong("revision_id"), rs.getString("role"), rs.getString("file_name"), rs.getString("mime"), rs.getLong("size_bytes"),
                rs.getString("sha256"), rs.getString("storage_path"), rs.getLong("material_id"), rs.getLong("org_id"), rs.getString("kind"));
    }

    /** 같은 사업장 · 같은 종류에 내용이 같은 파일이 이미 있는지 */
    public int sameFileCount(long siteId, String kind, String sha256, long exceptMaterialId) {
        return required(db.queryForObject("""
                SELECT count(DISTINCT m.id) FROM rnw_material m
                JOIN rnw_material_revision r ON r.id = m.current_revision_id
                JOIN rnw_material_file f ON f.revision_id = r.id
                WHERE m.site_id = ? AND m.kind = ? AND f.sha256 = ? AND m.id <> ? AND m.archived_at IS NULL""", Long.class, siteId, kind, sha256, exceptMaterialId)).intValue();
    }

    public void insertValues(long revisionId, long sourceFileId, List<ExtractedValue> values) {
        int sort = 0;
        for (ExtractedValue v : values) {
            db.update("""
                    INSERT INTO rnw_material_value(revision_id, section, field_key, label, sort_no, extracted_state, extracted_text, extracted_num, unit,
                                                    source_file_id, source_sheet, source_cell)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    revisionId, v.section(), v.key(), v.label(), sort++, v.state(), v.text(), v.num(), v.unit(), sourceFileId, v.sheet(), v.cell());
        }
    }

    /** Excel 이 그대로인 재업로드: 값과 확인 상태를 새 판으로 옮긴다. fileMap 은 앞 판 파일 번호 → 새 판 파일 번호 */
    public void copyValues(long fromRevision, long toRevision, Map<Long, Long> fileMap) {
        for (Map.Entry<Long, Long> e : fileMap.entrySet()) {
            db.update("""
                    INSERT INTO rnw_material_value(revision_id, section, field_key, label, sort_no, extracted_state, extracted_text, extracted_num, unit,
                                                    source_file_id, source_sheet, source_cell, source_page, review_state, reviewed_state, reviewed_text, reviewed_num, reviewed_by, reviewed_at)
                    SELECT ?, section, field_key, label, sort_no, extracted_state, extracted_text, extracted_num, unit,
                           ?, source_sheet, source_cell, source_page, review_state, reviewed_state, reviewed_text, reviewed_num, reviewed_by, reviewed_at
                    FROM rnw_material_value WHERE revision_id = ? AND source_file_id = ?""", toRevision, e.getValue(), fromRevision, e.getKey());
        }
    }

    public List<ValueRow> values(long revisionId) {
        return db.query("""
                SELECT v.*, f.file_name AS source_file_name, v.reviewed_at::text AS reviewed_at_text
                FROM rnw_material_value v LEFT JOIN rnw_material_file f ON f.id = v.source_file_id
                WHERE v.revision_id = ? ORDER BY v.sort_no, v.id""", (rs, i) -> {
            boolean corrected = "CORRECTED".equals(rs.getString("review_state"));
            return new ValueRow(rs.getLong("id"), rs.getString("section"), rs.getString("field_key"), rs.getString("label"), rs.getString("unit"),
                    corrected ? rs.getString("reviewed_state") : rs.getString("extracted_state"),
                    corrected ? rs.getString("reviewed_text") : rs.getString("extracted_text"),
                    corrected ? rs.getBigDecimal("reviewed_num") : rs.getBigDecimal("extracted_num"),
                    rs.getString("extracted_state"), rs.getString("extracted_text"), rs.getBigDecimal("extracted_num"), rs.getString("review_state"),
                    rs.getObject("source_file_id", Long.class), rs.getString("source_file_name"), rs.getString("source_sheet"), rs.getString("source_cell"),
                    rs.getObject("source_page", Integer.class), rs.getString("reviewed_at_text"));
        }, revisionId);
    }

    public Optional<StoredValue> storedValue(long valueId) {
        return db.query("""
                SELECT v.id, v.revision_id, v.extracted_text, v.source_file_id, v.source_sheet, v.source_cell, r.material_id, m.org_id, m.kind
                FROM rnw_material_value v JOIN rnw_material_revision r ON r.id = v.revision_id JOIN rnw_material m ON m.id = r.material_id
                WHERE v.id = ?""", (rs, i) -> new StoredValue(rs.getLong("id"), rs.getLong("revision_id"), rs.getString("extracted_text"),
                rs.getObject("source_file_id", Long.class), rs.getString("source_sheet"), rs.getString("source_cell"),
                rs.getLong("material_id"), rs.getLong("org_id"), rs.getString("kind")), valueId).stream().findFirst();
    }

    public void reviewValue(long valueId, String reviewState, String state, String text, BigDecimal num, Long userId) {
        db.update("""
                UPDATE rnw_material_value SET review_state = ?, reviewed_state = ?, reviewed_text = ?, reviewed_num = ?, reviewed_by = ?,
                       reviewed_at = CASE WHEN ? = 'UNREVIEWED' THEN NULL ELSE now() END WHERE id = ?""",
                reviewState, state, text, num, userId, reviewState, valueId);
    }

    /** 한 묶음의 확인 전 값을 사람이 한 번에 확인했다고 남긴다 */
    public int confirmSection(long revisionId, String section, long userId) {
        return db.update("""
                UPDATE rnw_material_value SET review_state = 'CONFIRMED', reviewed_by = ?, reviewed_at = now()
                WHERE revision_id = ? AND section = ? AND review_state = 'UNREVIEWED'""", userId, revisionId, section);
    }

    public long insertSurveyRow(long revisionId, SurveyRowRequest r, long userId) {
        return required(db.queryForObject("""
                INSERT INTO rnw_material_survey_row(revision_id, item, period, baseline_period, baseline_value, current_value, unit, criterion, criterion_met,
                                                     issue_cause, action_taken, method, source_file_id, source_page, created_by, updated_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""", Long.class,
                revisionId, r.item(), r.period(), r.baselinePeriod(), r.baselineValue(), r.currentValue(), r.unit(), r.criterion(), r.criterionMet(), r.issueCause(), r.actionTaken(), r.method(),
                r.sourceFileId(), r.sourcePage(), userId, userId));
    }

    public int updateSurveyRow(long rowId, long revisionId, SurveyRowRequest r, long userId) {
        return db.update("""
                UPDATE rnw_material_survey_row SET item = ?, period = ?, baseline_period = ?, baseline_value = ?, current_value = ?, unit = ?, criterion = ?, criterion_met = ?,
                       issue_cause = ?, action_taken = ?, method = ?, source_file_id = ?, source_page = ?, updated_by = ?, updated_at = now()
                WHERE id = ? AND revision_id = ?""",
                r.item(), r.period(), r.baselinePeriod(), r.baselineValue(), r.currentValue(), r.unit(), r.criterion(), r.criterionMet(), r.issueCause(), r.actionTaken(), r.method(),
                r.sourceFileId(), r.sourcePage(), userId, rowId, revisionId);
    }

    public int deleteSurveyRow(long rowId, long revisionId) {
        return db.update("DELETE FROM rnw_material_survey_row WHERE id = ? AND revision_id = ?", rowId, revisionId);
    }

    public List<SurveyRow> surveyRows(long revisionId) {
        return db.query("""
                SELECT x.*, f.file_name AS source_file_name, x.updated_at::text AS updated_at_text
                FROM rnw_material_survey_row x JOIN rnw_material_file f ON f.id = x.source_file_id
                WHERE x.revision_id = ? ORDER BY x.id""",
                (rs, i) -> new SurveyRow(rs.getLong("id"), rs.getString("item"), rs.getString("period"), rs.getString("baseline_period"), rs.getString("baseline_value"), rs.getString("current_value"),
                        rs.getString("unit"), rs.getString("criterion"), rs.getString("criterion_met"), rs.getString("issue_cause"), rs.getString("action_taken"), rs.getString("method"),
                        rs.getLong("source_file_id"), rs.getString("source_file_name"), rs.getInt("source_page"), rs.getString("updated_at_text")), revisionId);
    }

    /** 재업로드: 요약표를 새 판으로 옮긴다. fileMap 은 앞 판 파일 번호 → 새 판 파일 번호 */
    public void copySurveyRows(long fromRevision, long toRevision, Map<Long, Long> fileMap, long userId) {
        for (SurveyRow r : surveyRows(fromRevision)) {
            insertSurveyRow(toRevision, new SurveyRowRequest(r.item(), r.period(), r.baselinePeriod(), r.baselineValue(), r.currentValue(), r.unit(), r.criterion(), r.criterionMet(),
                    r.issueCause(), r.actionTaken(), r.method(), fileMap.get(r.sourceFileId()), r.sourcePage()), userId);
        }
    }

    public List<MaterialSummary> summariesOfSite(long siteId) {
        return db.query(SUMMARY + " AND m.site_id = ?" + SUMMARY_ORDER, MaterialRepository::summary, siteId);
    }

    public List<MaterialSummary> summariesOfOrg(long orgId) {
        return db.query(SUMMARY + " AND m.org_id = ?" + SUMMARY_ORDER, MaterialRepository::summary, orgId);
    }

    public List<MaterialSummary> summariesOfKind(String kind) {
        return db.query(SUMMARY + " AND m.kind = ?" + SUMMARY_ORDER, MaterialRepository::summary, kind);
    }

    public Optional<MaterialSummary> summary(long id) {
        return db.query(SUMMARY + " AND m.id = ?", MaterialRepository::summary, id).stream().findFirst();
    }

    private static MaterialSummary summary(ResultSet rs, int i) throws SQLException {
        return new MaterialSummary(rs.getLong("id"), rs.getLong("site_id"), rs.getString("site_name"), rs.getLong("org_id"), rs.getString("org_name"), rs.getString("kind"),
                rs.getInt("revision_no"), rs.getObject("report_year", Integer.class), rs.getObject("survey_round", Integer.class), rs.getString("survey_scope"),
                rs.getString("reference_date"), rs.getString("status"), rs.getString("extract_message"), rs.getString("mapping_version"), rs.getInt("file_count"),
                rs.getLong("size_bytes"), new ReviewCounts(rs.getInt("v_total"), rs.getInt("v_unreviewed"), rs.getInt("v_confirmed"), rs.getInt("v_corrected"), rs.getInt("v_excluded")),
                rs.getInt("survey_rows"), rs.getString("created_at"), rs.getString("title"));
    }

    public boolean siteHasMaterials(long siteId) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM rnw_material WHERE site_id = ?)", Boolean.class, siteId));
    }

    private static Long required(Long value) {
        if (value == null) throw new IllegalStateException("저장 결과가 없습니다");
        return value;
    }
}
