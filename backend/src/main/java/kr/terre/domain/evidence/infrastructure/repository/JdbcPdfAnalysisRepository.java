package kr.terre.domain.evidence.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.evidence.model.PdfAnalysisRepository;
import kr.terre.domain.evidence.infrastructure.PdfAnalysisUnitJson;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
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
    private final IndicatorInputService indicators;
    private static final String SELECT = """
            SELECT a.*,COALESCE(jsonb_agg(c.payload ORDER BY c.ordinal)
                FILTER (WHERE c.ordinal IS NOT NULL),'[]'::jsonb)::text AS candidates
            FROM pdf_analysis a LEFT JOIN pdf_evidence_candidate c ON c.analysis_id=a.id
            """;

    @Override
    @Transactional
    public Claim claim(long uploadId, long orgId, long memberId, String requestHash, String fileHash,
            String extractor, List<PdfAnalysis.Definition> indicators) {
        return claim(uploadId, orgId, memberId, requestHash, fileHash, extractor, indicators, false);
    }

    @Override
    @Transactional
    public Claim claim(long uploadId, long orgId, long memberId, String requestHash, String fileHash,
            String extractor, List<PdfAnalysis.Definition> indicators, boolean retry) {
        String token = UUID.randomUUID().toString();
        // 응답 상한 900초보다 긴 임대다. 중단된 실행만 재확보하고 이전 실행의 늦은 저장은 token으로 막는다.
        // 원문 오류는 재확보 중에도 남겨 검증된 완료 결과 전까지 승인 차단을 유지한다.
        List<Long> acquired = jdbc.query("""
                INSERT INTO pdf_analysis(upload_id,org_id,requested_by,request_hash,file_sha256,extractor,
                    indicators,status,lease_token,lease_until)
                VALUES(?,?,?,?,?,?,?::jsonb,'PROCESSING',?::uuid,clock_timestamp()+interval '930 seconds')
                ON CONFLICT(upload_id,request_hash) DO UPDATE SET
                    status='PROCESSING',lease_token=excluded.lease_token,lease_until=excluded.lease_until,
                    attempts=pdf_analysis.attempts+1,
                    updated_at=clock_timestamp()
                WHERE pdf_analysis.status='FAILED' OR (pdf_analysis.status='PARTIAL' AND ?::boolean) OR
                    (pdf_analysis.status='PROCESSING' AND pdf_analysis.lease_until<clock_timestamp())
                RETURNING id
                """, (rs, n) -> rs.getLong(1), uploadId, orgId, memberId, requestHash, fileHash, extractor,
                json.writeValueAsString(indicators), token, retry);
        long id = acquired.isEmpty() ? jdbc.queryForObject(
                "SELECT id FROM pdf_analysis WHERE upload_id=? AND request_hash=?", Long.class, uploadId, requestHash)
                : acquired.get(0);
        return new Claim(find(id).orElseThrow(), token, !acquired.isEmpty());
    }

    @Override
    @Transactional
    public boolean complete(long id, String token, PdfAnalysis.Result result) {
        var locked = jdbc.query("SELECT id FROM pdf_analysis WHERE id=? AND lease_token=?::uuid AND status='PROCESSING' FOR UPDATE",
                (rs, n) -> rs.getLong(1), id, token);
        if (locked.isEmpty()) return false;
        var previous = find(id).orElseThrow();
        if (!previous.units().isEmpty() && (result.status() == PdfAnalysis.Status.SUCCEEDED || result.status() == PdfAnalysis.Status.PARTIAL)
                && (result.candidates().size() < previous.candidates().size()
                    || !result.candidates().subList(0, previous.candidates().size()).equals(previous.candidates()))) {
            throw new IllegalArgumentException("기존 후보 순서를 유지한 채 새 후보를 추가해 주세요.");
        }
        if (!previous.units().isEmpty() && (result.status() == PdfAnalysis.Status.SUCCEEDED || result.status() == PdfAnalysis.Status.PARTIAL)
                && previous.units().stream().filter(u -> u.status() != PdfAnalysis.UnitStatus.FAILED)
                    .anyMatch(u -> !result.units().contains(u))) {
            throw new IllegalArgumentException("완료된 분석 단위를 보존해 주세요.");
        }
        int changed = jdbc.update("""
                UPDATE pdf_analysis SET status=?,page_count=?,error_code=?,warnings=?::jsonb,units=?::jsonb,
                    lease_token=NULL,lease_until=NULL,updated_at=clock_timestamp()
                WHERE id=? AND lease_token=?::uuid AND status='PROCESSING'
                """, result.status().name(), result.pageCount(), result.errorCode(),
                json.writeValueAsString(result.warnings()),
                json.writeValueAsString(result.units().stream().map(PdfAnalysisUnitJson::from).toList()), id, token);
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
    @Transactional
    public PdfAnalysis.RangeEvidence registerRanges(PdfAnalysis analysis, PdfAnalysis.Candidate candidate, Long siteId,
            String valueText, PdfAnalysis.RangeDetails details) {
        // 정의 확인과 근거 등록 사이에 관리자 갱신이 끼어들지 않도록 짧게 한 행만 잠근다.
        if (jdbc.query("SELECT id FROM indicator WHERE id=? FOR SHARE", (rs, n) -> rs.getLong(1),
                candidate.indicatorId()).isEmpty()) throw new CustomException(ErrorCode.INDICATOR_NOT_FOUND);
        // 지표 다음에 실행 행을 잠가 재확보·완료와 신규 승인을 같은 실행 기준으로 직렬화한다.
        if (jdbc.query("SELECT id FROM pdf_analysis WHERE id=? AND org_id=? FOR UPDATE", (rs, n) -> rs.getLong(1),
                analysis.id(), analysis.orgId()).isEmpty()) throw new CustomException(ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        var latest = find(analysis.id()).orElseThrow();
        if (latest.status() != PdfAnalysis.Status.SUCCEEDED && latest.status() != PdfAnalysis.Status.PARTIAL)
            throw new CustomException(ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        if (PdfAnalysis.sourceError(latest.errorCode())) throw new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND);
        if (details.analysisId() != latest.id() || details.ordinal() < 0 || details.ordinal() >= latest.candidates().size()
                || !latest.candidates().get(details.ordinal()).equals(candidate)
                || !latest.fileSha256().equals(analysis.fileSha256()) || !latest.extractor().equals(analysis.extractor())
                || !latest.indicators().equals(analysis.indicators()))
            throw new CustomException(ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        var input = indicators.activeDefinition(candidate.indicatorId())
                .orElseThrow(() -> new CustomException(ErrorCode.INDICATOR_NOT_FOUND));
        var current = indicators.screeningDefinitions(List.of(candidate.indicatorId())).stream().map(d ->
                new PdfAnalysis.Definition(d.id(), d.framework(), d.code(), d.name(), d.requirements(), d.inputType(), d.siteScoped())).toList();
        var captured = analysis.indicators().stream().filter(d -> d.id() == candidate.indicatorId()).findFirst();
        if (current.size() != 1 || captured.isEmpty() || !captured.get().equals(current.get(0))
                || !"corp".equals(input.evidenceRule()) || input.siteScoped() != (siteId != null))
            throw new CustomException(ErrorCode.PDF_ANALYSIS_DEFINITION_CHANGED);
        jdbc.update("""
                INSERT INTO evidence (org_id,site_id,indicator_id,value_text,source_kind,source_label,upload_id,
                    confidence,verification,class,origin_key,updated_at,pdf_range_details)
                VALUES (?,?,?,?,'MANUAL','PDF 원문 검토',?,'MEDIUM','VERIFIED','SECURED',?,clock_timestamp(),?::jsonb)
                ON CONFLICT (org_id, indicator_id, coalesce(site_id, 0), origin_key) DO NOTHING
                """, analysis.orgId(), siteId, candidate.indicatorId(), valueText, analysis.uploadId(),
                rangeOrigin(analysis.id(), details.ordinal()), json.writeValueAsString(details));
        return findRangeEvidence(analysis.orgId(), analysis.id(), details.ordinal(), siteId).orElseThrow();
    }

    @Override
    public Optional<PdfAnalysis.RangeEvidence> findRangeEvidence(long orgId, long analysisId, int ordinal, Long siteId) {
        return jdbc.query("""
                SELECT id,upload_id,indicator_id,site_id,value_text,updated_at,pdf_range_details::text AS details
                FROM evidence
                WHERE org_id=? AND origin_key=? AND coalesce(site_id, 0)=coalesce(?::bigint, 0)
                  AND pdf_range_details IS NOT NULL
                """, (rs, n) -> new PdfAnalysis.RangeEvidence(rs.getLong("id"), rs.getLong("upload_id"),
                    rs.getLong("indicator_id"), rs.getObject("site_id", Long.class), rs.getString("value_text"),
                    rs.getObject("updated_at", OffsetDateTime.class),
                    json.readValue(rs.getString("details"), PdfAnalysis.RangeDetails.class)),
                orgId, rangeOrigin(analysisId, ordinal), siteId).stream().findFirst();
    }

    private static String rangeOrigin(long analysisId, int ordinal) {
        return "pdf-range:" + analysisId + ":" + ordinal;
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
        List<PdfAnalysisUnitJson> units = json.readValue(rs.getString("units"),
                json.getTypeFactory().constructCollectionType(List.class, PdfAnalysisUnitJson.class));
        return new PdfAnalysis(id, rs.getLong("upload_id"), rs.getLong("org_id"),
                PdfAnalysis.Status.valueOf(rs.getString("status")), rs.getString("extractor"), rs.getInt("page_count"),
                rs.getString("error_code"), warnings, candidates, definitions, rs.getString("file_sha256"),
                rs.getInt("attempts"), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class),
                units == null ? List.of() : units.stream().map(PdfAnalysisUnitJson::toModel).toList());
    }
}
