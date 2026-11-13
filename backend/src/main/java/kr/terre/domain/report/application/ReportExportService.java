package kr.terre.domain.report.application;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import kr.terre.domain.evidence.application.MaterialAccessService;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.report.model.ExportJob;
import kr.terre.domain.report.model.ReportExporter;
import kr.terre.domain.report.model.ReportExportStore;
import kr.terre.domain.report.model.ReportFileStorage;
import kr.terre.domain.report.model.ReportFormat;
import kr.terre.domain.report.model.ReportSnapshotSource;
import kr.terre.domain.report.model.ReportStatus;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.DeserializationFeature;

/** 생성 시점 자료 고정과 파일 생성의 경계를 분리한다. PDF도 같은 스냅샷을 사용한다(#85). */
@Service
public class ReportExportService {
    private final ReportExportStore store;
    private final ReportFileStorage files;
    private final List<ReportSnapshotSource> sources;
    private final List<ReportExporter> exporters;
    private final OrganizationService organizations;
    private final SiteAccess sites;
    private final IssueAccessService issueAccess;
    private final ObjectMapper json;
    private final ReportExportWorker worker;
    private final Executor executor;
    private final TransactionTemplate transactions;
    private final MaterialAccessService materialAccess;

    public ReportExportService(ReportExportStore store, ReportFileStorage files, List<ReportSnapshotSource> sources,
            List<ReportExporter> exporters, OrganizationService organizations, SiteAccess sites,
            IssueAccessService issueAccess, ObjectMapper json, ReportExportWorker worker,
            @Qualifier("reportExportExecutor") Executor executor,
            @Qualifier("reportExportTransactions") TransactionTemplate transactions,
            MaterialAccessService materialAccess) {
        this.store = store;
        this.files = files;
        this.sources = sources;
        this.exporters = exporters;
        this.organizations = organizations;
        this.sites = sites;
        this.issueAccess = issueAccess;
        this.json = json;
        this.worker = worker;
        this.executor = executor;
        this.transactions = transactions;
        this.materialAccess = materialAccess;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public ExportJob create(Actor actor, Long org, ReportFormat format, String framework, Long siteId) {
        long orgId = targetOrg(actor, org);
        requireExportAccess(actor);
        if (format == null || framework == null || framework.isBlank()) throw new CustomException(ErrorCode.INVALID_REQUEST);
        if (exporters.stream().noneMatch(e -> e.supports(format))) throw new CustomException(ErrorCode.REPORT_EXPORT_FORMAT_NOT_READY);
        if (siteId != null && !sites.belongsToOrg(siteId, orgId)) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        // 공통 판정/대응률 구현이 없을 때 0건짜리 정상 보고서를 만들지 않는다.
        if (sources.size() != 1) throw new CustomException(ErrorCode.REPORT_EXPORT_SOURCE_NOT_READY);
        // 사업장이 0곳이면(sitesOf 가 빈 목록) 빈 보고서가 만들어지므로 스냅샷을 찍기 전에 막는다.
        // 서버 구성 검사(수집기 준비) 뒤에 둬서, 수집기가 없을 때는 기존처럼 '준비 중'으로 답한다.
        if (sites.sitesOf(orgId).isEmpty()) throw new CustomException(ErrorCode.REPORT_EXPORT_NO_SITE);
        var viewer = new ReportSnapshotSource.Viewer(actor.memberId(), actor.role().name(), actor.orgId());
        Map<String, Object> snapshot = detached(sources.get(0).capture(orgId, framework, siteId, viewer));
        requireSnapshot(snapshot);
        snapshot.put("schemaVersion", 1);
        var job = store.create(orgId, actor.memberId(), format, framework, siteId, snapshot);
        // DB 커밋 전 worker가 실행되거나, 롤백된 요청의 파일이 생기는 것을 막는다.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    executor.execute(() -> worker.build(job.id()));
                } catch (RuntimeException rejected) {
                    transactions.executeWithoutResult(tx -> store.fail(job.id(), "보고서 생성 요청이 많습니다. 다시 요청해 주세요."));
                }
            }
        });
        return job;
    }

    @Transactional(readOnly = true)
    public ExportJob get(Actor actor, long id) { return visible(actor, id); }

    @Transactional(readOnly = true)
    public List<ExportJob> list(Actor actor, Long org) {
        return store.list(targetOrg(actor, org)).stream().filter(job -> canReadSnapshot(actor,job)).toList();
    }

    @Transactional(readOnly = true)
    public ExportFile download(Actor actor, long id) {
        var job = visible(actor, id);
        requireExportAccess(actor);
        if (job.status() != ReportStatus.DONE || job.filePath() == null) throw new CustomException(ErrorCode.REPORT_EXPORT_NOT_READY);
        try {
            return new ExportFile(files.read(job.orgId(), id, job.format(), job.filePath()), fileName(job),
                    job.format() == ReportFormat.XLSX
                            ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" : "application/pdf");
        } catch (IOException | IllegalArgumentException missing) {
            throw new CustomException(ErrorCode.REPORT_EXPORT_NOT_FOUND);
        }
    }

    public record ExportFile(byte[] content, String fileName, String contentType) { }

    public static String fileName(ExportJob job) {
        String framework = job.framework().replaceAll("[^A-Za-z0-9_-]", "_");
        return "Terre_" + framework + "_" + job.createdAt().toLocalDate() + "_" + job.id()
                + "." + job.format().name().toLowerCase(java.util.Locale.ROOT);
    }

    private ExportJob visible(Actor actor, long id) {
        requireActor(actor);
        return store.find(id).filter(job -> actor.role() != MemberRole.CORP
                || (actor.orgId() != null && actor.orgId() == job.orgId()))
                .filter(job -> canReadSnapshot(actor,job))
                .orElseThrow(() -> new CustomException(ErrorCode.REPORT_EXPORT_NOT_FOUND));
    }

    private boolean canReadSnapshot(Actor actor, ExportJob job) {
        if(actor.role()!=MemberRole.CONSULTANT) return true;
        var snapshot=store.snapshot(job.id());
        // 저장된 보고서를 다시 만들지 않고 당시 첨부 참조의 현재 열람 권한만 확인한다.
        return snapshot!=null && readableUploads(actor, job.orgId(), null, snapshot);
    }

    private boolean readableUploads(Actor actor, long orgId, Long indicatorId, Object value) {
        if (value instanceof Map<?, ?> map) {
            try {
                Long rowIndicator = map.get("indicatorId") instanceof Number n
                        ? Long.valueOf(new BigDecimal(n.toString()).longValueExact()) : indicatorId;
                if (map.get("uploadId") != null) {
                    long id = new BigDecimal(map.get("uploadId").toString()).longValueExact();
                    if (id <= 0 || !readableUpload(actor, orgId, rowIndicator, id, map)) return false;
                }
                return map.values().stream().allMatch(item -> readableUploads(actor, orgId, rowIndicator, item));
            } catch (NumberFormatException | ArithmeticException | DateTimeParseException invalid) {
                return false;
            }
        }
        return !(value instanceof List<?> list) || list.stream().allMatch(item -> readableUploads(actor, orgId, indicatorId, item));
    }

    private boolean readableUpload(Actor actor, long orgId, Long indicatorId, long uploadId, Map<?, ?> row) {
        if (indicatorId == null || !(row.get("siteId") instanceof Number site) || !(row.get("updatedAt") instanceof String updatedAt)) {
            return materialAccess.canReadUpload(actor, uploadId);
        }
        return materialAccess.canReadReportEvidence(actor, orgId, new BigDecimal(site.toString()).longValueExact(),
                indicatorId, uploadId, OffsetDateTime.parse(updatedAt));
    }

    private long targetOrg(Actor actor, Long org) {
        requireActor(actor);
        Long target = actor.role() == MemberRole.CORP ? actor.orgId() : org;
        if (target == null || target <= 0 || organizations.nameOf(target).isEmpty()) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "기업을 먼저 골라 주세요.");
        }
        return target;
    }

    private void requireExportAccess(Actor actor) {
        if (issueAccess.context(actor).limited()) throw new CustomException(ErrorCode.REPORT_EXPORT_PAYMENT_REQUIRED);
    }

    private static void requireActor(Actor actor) {
        if (actor == null || actor.role() == null || (actor.role() == MemberRole.CORP && actor.orgId() == null)) {
            throw new CustomException(ErrorCode.FORBIDDEN);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> detached(Map<String, Object> data) {
        if (data == null) return null;
        Map<String, Object> copy = json.readerFor(Map.class)
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readValue(json.writeValueAsString(data));
        return new LinkedHashMap<>(copy);
    }

    private static void requireSnapshot(Map<String, Object> data) {
        if (data == null || !(data.get("org") instanceof Map<?, ?>) || !(data.get("framework") instanceof Map<?, ?>)
                || !(data.get("coverage") instanceof Map<?, ?>) || !(data.get("leap") instanceof Map<?, ?>)
                || !(data.get("indicators") instanceof List<?>) || !(data.get("sites") instanceof List<?>)
                || !(data.get("tableVersions") instanceof List<?>) || !(data.get("sources") instanceof List<?>)
                || !(data.get("generatedAt") instanceof String)) {
            throw new CustomException(ErrorCode.REPORT_EXPORT_SOURCE_NOT_READY);
        }
    }
}
