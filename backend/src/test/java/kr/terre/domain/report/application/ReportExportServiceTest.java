package kr.terre.domain.report.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** 스냅샷 수집기는 합성 자료다. #59/#84의 실제 집계 정확성을 통과로 대신하지 않는다. */
class ReportExportServiceTest {
    private final ReportExportStore store = mock(ReportExportStore.class);
    private final ReportFileStorage files = mock(ReportFileStorage.class);
    private final ReportSnapshotSource source = mock(ReportSnapshotSource.class);
    private final ReportExporter exporter = mock(ReportExporter.class);
    private final OrganizationService organizations = mock(OrganizationService.class);
    private final SiteAccess sites = mock(SiteAccess.class);
    private final IssueAccessService access = mock(IssueAccessService.class);
    private final ReportExportWorker worker = mock(ReportExportWorker.class);
    private final Executor executor = mock(Executor.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final MaterialAccessService materialAccess = mock(MaterialAccessService.class);
    private final Actor corp = new Actor(11, MemberRole.CORP, 101L);
    private final Actor staff = new Actor(12, MemberRole.CONSULTANT, null);
    private ReportExportService service;
    private ExportJob queued;

    @BeforeEach
    void prepare() {
        TransactionSynchronizationManager.initSynchronization();
        service = service(List.of(source));
        queued = job(ReportStatus.QUEUED, null);
        when(organizations.nameOf(101)).thenReturn(Optional.of("합성 기업"));
        when(organizations.nameOf(202)).thenReturn(Optional.of("다른 합성 기업"));
        when(access.context(any())).thenReturn(new IssueAccessService.Context(false, "FREE", false,
                "AVAILABLE", List.of("FIRST"), 1));
        when(exporter.supports(ReportFormat.XLSX)).thenReturn(true);
        // 기업 101 은 기본으로 사업장 1곳을 가진다. 이게 없으면 사업장 0곳 검사(#163)에 걸려 다른 생성 테스트가 막힌다.
        when(sites.sitesOf(101)).thenReturn(List.of(new SiteAccess.SiteRef(501, "합성 사업장")));
        when(source.capture(101, "TNFD", null, new ReportSnapshotSource.Viewer(11, "CORP", 101L))).thenReturn(snapshot());
        when(store.create(eq(101L), eq(11L), eq(ReportFormat.XLSX), eq("TNFD"), any(), anyMap()))
                .thenReturn(queued);
        // afterCommit에서 사용할 별도 트랜잭션의 본문만 수행한다. DB 커밋은 통합 시험에서 확인한다.
        doAnswer(invocation -> {
            Consumer<TransactionStatus> body = invocation.getArgument(0);
            body.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactions).executeWithoutResult(any());
    }

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void corporationUsesItsOwnOrganizationAndSubmitsOnlyAfterCommit() {
        assertThat(service.create(corp, 202L, ReportFormat.XLSX, "TNFD", null)).isSameAs(queued);
        verify(source).capture(101, "TNFD", null, new ReportSnapshotSource.Viewer(11, "CORP", 101L));
        verifyNoInteractions(executor, worker);
        commit();
        var submitted = ArgumentCaptor.forClass(Runnable.class);
        verify(executor).execute(submitted.capture());
        submitted.getValue().run();
        verify(worker).build(71);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void snapshotIsDeeplyDetachedAndSiteIsOnlyPassedAsMapContext() {
        Map<String, Object> original = snapshot();
        var rows = new ArrayList<Map<String, Object>>();
        rows.add(new LinkedHashMap<>(Map.of("id", 501L, "name", "처음 사업장")));
        rows.add(new LinkedHashMap<>(Map.of("id", 502L, "name", "두 번째 사업장")));
        original.put("sites", rows);
        when(sites.belongsToOrg(501, 101)).thenReturn(true);
        when(source.capture(101, "TNFD", 501L, new ReportSnapshotSource.Viewer(11, "CORP", 101L))).thenReturn(original);

        service.create(corp, null, ReportFormat.XLSX, "TNFD", 501L);
        var data = ArgumentCaptor.forClass(Map.class);
        verify(store).create(eq(101L), eq(11L), eq(ReportFormat.XLSX), eq("TNFD"), eq(501L), data.capture());
        rows.get(0).put("name", "나중 이름");
        rows.clear();
        var frozen = (List<Map<String, Object>>) data.getValue().get("sites");
        assertThat(frozen).hasSize(2);
        assertThat(frozen.get(0).get("name")).isEqualTo("처음 사업장");
        assertThat(data.getValue()).containsEntry("schemaVersion", 1);
        assertThat(original).doesNotContainKey("schemaVersion");
    }

    @Test
    void missingOrAmbiguousSnapshotSourceNeverCreatesAnEmptyReport() {
        expect(ErrorCode.REPORT_EXPORT_SOURCE_NOT_READY,
                () -> service(List.of()).create(corp, null, ReportFormat.XLSX, "TNFD", null));
        expect(ErrorCode.REPORT_EXPORT_SOURCE_NOT_READY,
                () -> service(List.of(source, mock(ReportSnapshotSource.class)))
                        .create(corp, null, ReportFormat.XLSX, "TNFD", null));
        verifyNoInteractions(store, executor);
    }

    @Test
    void incompleteSnapshotIsNotReportedAsSuccessfulZeroCoverage() {
        when(source.capture(101, "TNFD", null, new ReportSnapshotSource.Viewer(11, "CORP", 101L))).thenReturn(Map.of("sites", List.of()));
        expect(ErrorCode.REPORT_EXPORT_SOURCE_NOT_READY,
                () -> service.create(corp, null, ReportFormat.XLSX, "TNFD", null));
        verifyNoInteractions(store, executor);
    }

    @Test
    void sourceFailureDoesNotCreateOrScheduleAJob() {
        when(source.capture(101, "TNFD", null, new ReportSnapshotSource.Viewer(11, "CORP", 101L))).thenThrow(new IllegalStateException("합성 수집 실패"));
        assertThatThrownBy(() -> service.create(corp, null, ReportFormat.XLSX, "TNFD", null))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(store, executor);
    }

    @Test
    void unsupportedPdfAndForeignSiteFailBeforeSnapshotCapture() {
        expect(ErrorCode.REPORT_EXPORT_FORMAT_NOT_READY,
                () -> service.create(corp, null, ReportFormat.PDF, "TNFD", null));
        expect(ErrorCode.SITE_NOT_FOUND,
                () -> service.create(corp, null, ReportFormat.XLSX, "TNFD", 999L));
        verifyNoInteractions(source, store, executor);
    }

    @Test
    void freePlanLockRejectsCreationBeforeCapturingPrivateReportData() {
        when(access.context(corp)).thenReturn(new IssueAccessService.Context(true, "FREE", true,
                "AVAILABLE", List.of("FIRST"), 1));
        expect(ErrorCode.REPORT_EXPORT_PAYMENT_REQUIRED,
                () -> service.create(corp, null, ReportFormat.XLSX, "TNFD", null));
        verifyNoInteractions(source, store, files, executor);
    }

    @Test
    void organizationWithoutAnySiteCannotCreateReportBeforeSnapshotCapture() {
        // 준비(Given): 기업 101 의 사업장 목록이 비어 있다(회원가입 직후처럼 사업장 0곳).
        when(sites.sitesOf(101)).thenReturn(List.of());

        // 실행(When) + 검증(Then): CORP 가 기업 단위(siteId=null)로 내보내기를 요청하면
        // 사업장이 없으므로 REPORT_EXPORT_NO_SITE 로 거절돼야 한다(빈 보고서를 만들지 않기 위해).
        expect(ErrorCode.REPORT_EXPORT_NO_SITE,
                () -> service.create(corp, null, ReportFormat.XLSX, "TNFD", null));
        // 검증(Then): 거절은 스냅샷 캡처 전에 일어나야 하므로 source.capture 는 한 번도 불리지 않아야 한다.
        verify(source, never()).capture(anyLong(), any(), any(), any());
        // 검증(Then): 내보내기 작업이 저장되면 안 되므로 store.create 도 한 번도 불리지 않아야 한다.
        verify(store, never()).create(anyLong(), anyLong(), any(), any(), any(), anyMap());
        // 검증(Then): 작업이 없으니 비동기 실행기(executor)에도 아무것도 넘어가지 않아야 한다.
        verifyNoInteractions(executor);
    }

    @Test
    void queueRejectionRecordsFailureAfterCommit() {
        doThrow(new RejectedExecutionException("합성 대기열 포화")).when(executor).execute(any());
        service.create(corp, null, ReportFormat.XLSX, "TNFD", null);
        commit();
        verify(store).fail(eq(71L), eq("보고서 생성 요청이 많습니다. 다시 요청해 주세요."));
        verifyNoInteractions(worker, files);
    }

    @Test
    void anotherCompanyCannotInspectOrDownloadAReport() {
        var foreign = mock(ExportJob.class);
        when(foreign.orgId()).thenReturn(202L);
        when(store.find(71)).thenReturn(Optional.of(foreign));
        expect(ErrorCode.REPORT_EXPORT_NOT_FOUND, () -> service.get(corp, 71));
        expect(ErrorCode.REPORT_EXPORT_NOT_FOUND, () -> service.download(corp, 71));
        verifyNoInteractions(files);
    }

    @Test
    void queuedOrFailedReportCannotBeDownloaded() {
        for (ReportStatus state : List.of(ReportStatus.QUEUED, ReportStatus.RUNNING, ReportStatus.FAILED)) {
            var unfinished = job(state, null);
            when(store.find(71)).thenReturn(Optional.of(unfinished));
            expect(ErrorCode.REPORT_EXPORT_NOT_READY, () -> service.download(corp, 71));
        }
        verifyNoInteractions(files);
    }

    @Test
    void completedReportReturnsStoredBytesAndSafeAttachmentMetadata() throws Exception {
        var done = job(ReportStatus.DONE, "synthetic/path/71.xlsx");
        when(store.find(71)).thenReturn(Optional.of(done));
        byte[] content = {80, 75, 3, 4, 71};
        when(files.read(101, 71, ReportFormat.XLSX, "synthetic/path/71.xlsx")).thenReturn(content);
        var result = service.download(corp, 71);
        assertThat(result.content()).containsExactly(content);
        assertThat(result.fileName()).isEqualTo("Terre_TNFD_2026-11-03_71.xlsx");
        assertThat(result.contentType()).isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        verifyNoInteractions(source, worker, executor);
    }

    @Test
    void missingStoredFileDoesNotExposeServerPaths() throws Exception {
        var done = job(ReportStatus.DONE, "synthetic/private/71.xlsx");
        when(store.find(71)).thenReturn(Optional.of(done));
        when(files.read(anyLong(), anyLong(), any(), any())).thenThrow(new IOException("synthetic/private/71.xlsx"));
        expect(ErrorCode.REPORT_EXPORT_NOT_FOUND, () -> service.download(corp, 71));
    }

    @Test
    void corporateListIgnoresOtherOrgAndStaffMustSelectExistingOrg() {
        when(store.list(101)).thenReturn(List.of(queued));
        assertThat(service.list(corp, 202L)).containsExactly(queued);
        verify(store).list(101);
        expect(ErrorCode.INVALID_REQUEST, () -> service.list(staff, null));
        expect(ErrorCode.FORBIDDEN, () -> service.list(null, 101L));
        expect(ErrorCode.INVALID_REQUEST, () -> service.list(staff, 909L));
    }

    @Test
    void privateAttachmentInsideFrozenReportBlocksConsultantGetListAndDownload() {
        var done=job(ReportStatus.DONE,"synthetic/private/71.xlsx");
        var frozen=snapshot();
        var privateRow=Map.of("uploadId",444L,"valueText","synthetic private survey value");
        frozen.put("indicators",List.of(Map.of("sites",List.of(Map.of("evidence",List.of(privateRow))))));
        when(store.find(71)).thenReturn(Optional.of(done));
        when(store.list(101)).thenReturn(List.of(done));
        when(store.snapshot(71)).thenReturn(frozen);
        when(materialAccess.canReadUpload(staff,444)).thenReturn(false);

        expect(ErrorCode.REPORT_EXPORT_NOT_FOUND,()->service.get(staff,71));
        expect(ErrorCode.REPORT_EXPORT_NOT_FOUND,()->service.download(staff,71));
        assertThat(service.list(staff,101L)).isEmpty();
        assertThat(frozen.get("indicators")).isEqualTo(List.of(Map.of("sites",List.of(Map.of("evidence",List.of(privateRow))))));
        verifyNoInteractions(files,worker,executor);
    }

    @Test
    void ownerAndAdministratorStillReadTheSameStoredPrivateReport() throws Exception {
        var done=job(ReportStatus.DONE,"synthetic/private/71.xlsx");
        when(store.find(71)).thenReturn(Optional.of(done));
        when(files.read(101,71,ReportFormat.XLSX,"synthetic/private/71.xlsx")).thenReturn(new byte[]{1,2});
        for(var actor:List.of(corp,new Actor(13,MemberRole.ADMIN,null))) {
            assertThat(service.get(actor,71)).isEqualTo(done);
            assertThat(service.download(actor,71).content()).containsExactly(1,2);
        }
        verify(store,never()).snapshot(anyLong());
        verifyNoInteractions(materialAccess);
    }

    @Test
    void consultantKeepsAccessToLegacyReportsAndLegacyAttachments() throws Exception {
        var done=job(ReportStatus.DONE,"synthetic/71.xlsx");
        var frozen=snapshot();
        frozen.put("indicators",List.of(Map.of("evidence",List.of(Map.of("uploadId",444L,"valueText","legacy")))));
        when(store.find(71)).thenReturn(Optional.of(done));
        when(store.list(101)).thenReturn(List.of(done));
        when(store.snapshot(71)).thenReturn(frozen);
        when(materialAccess.canReadUpload(staff,444)).thenReturn(true);
        when(files.read(101,71,ReportFormat.XLSX,"synthetic/71.xlsx")).thenReturn(new byte[]{1,2});
        assertThat(service.get(staff,71)).isEqualTo(done);
        assertThat(service.list(staff,101L)).containsExactly(done);
        assertThat(service.download(staff,71).content()).containsExactly(1,2);
        frozen.put("indicators",List.of());
        assertThat(service.get(staff,71)).isEqualTo(done);
    }

    @Test
    void consultantListOnlyExcludesJobsContainingPrivateReferences() {
        var privateJob=job(ReportStatus.DONE,"synthetic/private.xlsx");
        var publicJob=job(ReportStatus.DONE,"synthetic/public.xlsx");
        when(publicJob.id()).thenReturn(72L);
        when(store.list(101)).thenReturn(List.of(privateJob,publicJob));
        when(store.snapshot(71)).thenReturn(Map.of("nested",List.of(Map.of("uploadId",444L))));
        when(store.snapshot(72)).thenReturn(snapshot());
        when(materialAccess.canReadUpload(staff,444)).thenReturn(false);
        assertThat(service.list(staff,101L)).containsExactly(publicJob);
    }

    @Test
    void missingOrUnreadableSnapshotNeverReturnsStoredBytesToConsultant() {
        var done=job(ReportStatus.DONE,"synthetic/private.xlsx");
        when(store.find(71)).thenReturn(Optional.of(done));
        when(store.snapshot(71)).thenReturn(null);
        expect(ErrorCode.REPORT_EXPORT_NOT_FOUND,()->service.download(staff,71));
        when(store.snapshot(71)).thenThrow(new IllegalStateException("synthetic snapshot unavailable"));
        assertThatThrownBy(()->service.download(staff,71)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(files);
    }

    @Test
    @SuppressWarnings("unchecked")
    void storageFailureDoesNotDeleteAnUnownedExistingFileAndPersistsSafeFailureMessage() throws Exception {
        var tx = mock(TransactionTemplate.class);
        doAnswer(invocation -> ((TransactionCallback<Object>) invocation.getArgument(0))
                .doInTransaction(mock(TransactionStatus.class))).when(tx).execute(any());
        doAnswer(invocation -> {
            ((Consumer<TransactionStatus>) invocation.getArgument(0)).accept(mock(TransactionStatus.class));
            return null;
        }).when(tx).executeWithoutResult(any());
        var actualWorker = new ReportExportWorker(store, files, List.of(exporter), tx);
        when(store.start(71)).thenReturn(true);
        when(store.find(71)).thenReturn(Optional.of(queued));
        when(store.snapshot(71)).thenReturn(snapshot());
        when(exporter.export(anyMap())).thenReturn(new byte[]{1, 2});
        when(files.save(eq(101L), eq(71L), eq(ReportFormat.XLSX), any()))
                .thenThrow(new IOException("synthetic/private/secret-path"));

        actualWorker.build(71);
        verify(files, never()).delete(anyLong(), anyLong(), any());
        verify(store).fail(71, "보고서를 만들지 못했습니다. 다시 요청해 주세요.");
        verify(store, never()).complete(anyLong(), any());
    }

    @Test
    void completionFailureAfterSuccessfulSaveCleansOnlyThisJobsNewFile() throws Exception {
        var actualWorker = immediateWorker();
        var running = job(ReportStatus.RUNNING, null);
        when(store.start(71)).thenReturn(true);
        when(store.find(71)).thenReturn(Optional.of(queued), Optional.of(running));
        when(store.snapshot(71)).thenReturn(snapshot());
        when(exporter.export(anyMap())).thenReturn(new byte[]{1, 2});
        when(files.save(eq(101L), eq(71L), eq(ReportFormat.XLSX), any())).thenReturn("synthetic/71.xlsx");
        doThrow(new IllegalStateException("합성 완료 저장 실패")).when(store).complete(71, "synthetic/71.xlsx");
        actualWorker.build(71);
        verify(files).delete(101, 71, ReportFormat.XLSX);
        verify(store).fail(71, "보고서를 만들지 못했습니다. 다시 요청해 주세요.");
    }

    @Test
    void completionExceptionAfterDoneKeepsCommittedFileAndStatus() throws Exception {
        var actualWorker = immediateWorker();
        var done = job(ReportStatus.DONE, "synthetic/71.xlsx");
        when(store.start(71)).thenReturn(true);
        when(store.find(71)).thenReturn(Optional.of(queued), Optional.of(done));
        when(store.snapshot(71)).thenReturn(snapshot());
        when(exporter.export(anyMap())).thenReturn(new byte[]{1, 2});
        when(files.save(eq(101L), eq(71L), eq(ReportFormat.XLSX), any())).thenReturn("synthetic/71.xlsx");
        doThrow(new IllegalStateException("합성 커밋 후 알림 실패")).when(store).complete(71, "synthetic/71.xlsx");
        actualWorker.build(71);
        verify(files, never()).delete(anyLong(), anyLong(), any());
        verify(store, never()).fail(anyLong(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void workerDoesNotBuildAnAlreadyClaimedJobTwice() throws Exception {
        var tx = mock(TransactionTemplate.class);
        doAnswer(invocation -> ((TransactionCallback<Object>) invocation.getArgument(0))
                .doInTransaction(mock(TransactionStatus.class))).when(tx).execute(any());
        when(store.start(71)).thenReturn(false);
        new ReportExportWorker(store, files, List.of(exporter), tx).build(71);
        verifyNoInteractions(files);
        verify(exporter, never()).export(anyMap());
    }

    private ReportExportService service(List<ReportSnapshotSource> sources) {
        return new ReportExportService(store, files, sources, List.of(exporter), organizations, sites,
                access, JsonMapper.builder().build(), worker, executor, transactions,materialAccess);
    }

    @SuppressWarnings("unchecked")
    private ReportExportWorker immediateWorker() {
        var tx = mock(TransactionTemplate.class);
        doAnswer(invocation -> ((TransactionCallback<Object>) invocation.getArgument(0))
                .doInTransaction(mock(TransactionStatus.class))).when(tx).execute(any());
        doAnswer(invocation -> {
            ((Consumer<TransactionStatus>) invocation.getArgument(0)).accept(mock(TransactionStatus.class));
            return null;
        }).when(tx).executeWithoutResult(any());
        return new ReportExportWorker(store, files, List.of(exporter), tx);
    }

    private static void commit() {
        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) sync.afterCommit();
    }

    private static void expect(ErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(CustomException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    private static ExportJob job(ReportStatus status, String path) {
        var job = mock(ExportJob.class);
        when(job.id()).thenReturn(71L);
        when(job.orgId()).thenReturn(101L);
        when(job.format()).thenReturn(ReportFormat.XLSX);
        when(job.status()).thenReturn(status);
        when(job.framework()).thenReturn("TNFD");
        when(job.filePath()).thenReturn(path);
        when(job.createdAt()).thenReturn(OffsetDateTime.parse("2026-11-03T12:00:00+09:00"));
        return job;
    }

    private static Map<String, Object> snapshot() {
        var data = new LinkedHashMap<String, Object>();
        data.put("org", Map.of("id", 101, "name", "합성 기업"));
        data.put("framework", Map.of("code", "TNFD", "name", "TNFD"));
        data.put("coverage", Map.of("total", 0, "pct", 0, "counts", Map.of()));
        data.put("leap", Map.of("stages", List.of()));
        data.put("indicators", List.of());
        data.put("sites", List.of());
        data.put("tableVersions", List.of());
        data.put("sources", List.of("합성 출처"));
        data.put("generatedAt", "2026-11-03 12:00");
        return data;
    }
}
