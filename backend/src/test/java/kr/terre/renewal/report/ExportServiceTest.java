package kr.terre.renewal.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import kr.terre.domain.report.application.ReportExportService;
import kr.terre.domain.report.application.ReportExportWorker;
import kr.terre.domain.report.model.ExportJob;
import kr.terre.domain.report.model.ReportExportStore;
import kr.terre.domain.report.model.ReportFormat;
import kr.terre.domain.report.model.ReportStatus;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.renewal.report.dto.ExportRequest;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

class ExportServiceTest {
    private final ReportService reports = mock(ReportService.class);
    private final CoverageService coverage = mock(CoverageService.class);
    private final ReportExportStore store = mock(ReportExportStore.class);
    private final ReportExportService nativeExports = mock(ReportExportService.class);
    private final ReportExportWorker worker = mock(ReportExportWorker.class);
    private final Executor executor = mock(Executor.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final IssueAccessService access = mock(IssueAccessService.class);
    private final SiteAccess sites = mock(SiteAccess.class);
    private final Actor corp = new Actor(11, "CORP", 101L, "PRO", "corp@example.test", "합성 담당자");
    private final Actor consultant = new Actor(12, "CONSULTANT", null, null, "staff@example.test", "합성 컨설턴트");
    private final ExportService service = new ExportService(reports, coverage, store, nativeExports, worker,
            executor, transactions, access, sites);

    @BeforeEach
    void prepare() {
        TransactionSynchronizationManager.initSynchronization();
        when(coverage.targetOrg(any(), any())).thenReturn(101L);
        when(access.context(any())).thenReturn(new IssueAccessService.Context(false, "PRO", false,
                "AVAILABLE", List.of("FIRST"), 1));
    }

    @AfterEach
    void clearSynchronization() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void noActiveSiteRejectsBothFormatsForCorporationAndConsultantBeforeCaptureOrScheduling() {
        when(sites.sitesOf(101)).thenReturn(List.of());
        for (Actor actor : List.of(corp, consultant)) {
            for (String format : List.of("PDF", "XLSX")) {
                expect(ErrorCode.REPORT_EXPORT_NO_SITE,
                        () -> service.create(actor, request(format, null, null), 101L));
            }
        }
        verifyNoInteractions(reports, store, nativeExports, worker, executor, transactions);
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    @Test
    void foreignMapAndScopeSitesRemainNotFoundBeforeTheNoSiteConflict() {
        for (Actor actor : List.of(corp, consultant)) {
            expect(ErrorCode.SITE_NOT_FOUND,
                    () -> service.create(actor, request("PDF", 999L, null), 101L));
            expect(ErrorCode.SITE_NOT_FOUND,
                    () -> service.create(actor, request("XLSX", null, 999L), 101L));
        }
        verify(sites, never()).sitesOf(anyLong());
        verifyNoInteractions(reports, store, worker, executor);
    }

    @Test
    void paymentAndRequestValidationStillPrecedeTheNoSiteConflict() {
        expect(ErrorCode.INVALID_REQUEST,
                () -> service.create(corp, request("CSV", null, null), 101L));
        expect(ErrorCode.INVALID_REQUEST,
                () -> service.create(corp, new ExportRequest(" ", "PDF", null, null, null), 101L));
        when(access.context(corp.toNative())).thenReturn(new IssueAccessService.Context(true, "FREE", true,
                "AVAILABLE", List.of("FIRST"), 1));
        expect(ErrorCode.REPORT_EXPORT_PAYMENT_REQUIRED,
                () -> service.create(corp, request("PDF", null, null), 101L));
        verifyNoInteractions(sites, reports, store, worker, executor);
    }

    @Test
    void existingSiteWithoutDiagnosisStillCreatesBothFormatsForBothRolesAfterCommit() {
        when(sites.sitesOf(101)).thenReturn(List.of(new SiteAccess.SiteRef(501, "진단 전 사업장")));
        when(reports.snapshot(any(), eq("TNFD"), eq(101L), eq(null), eq(null)))
                .thenAnswer(invocation -> new LinkedHashMap<>(Map.of("assessments", List.of())));
        when(store.create(eq(101L), anyLong(), any(), eq("TNFD"), eq(null), anyMap()))
                .thenAnswer(invocation -> job(invocation.getArgument(2)));

        for (Actor actor : List.of(corp, consultant)) {
            for (String format : List.of("PDF", "XLSX")) {
                var result = service.create(actor, request(format, null, null), 101L);
                assertThat(result.status()).isEqualTo("QUEUED");
                assertThat(result.format()).isEqualTo(format);
            }
        }
        verifyNoInteractions(executor, worker);
        assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(4);
    }

    @Test
    void storedReportStatusListAndDownloadRemainAvailableWithoutCurrentSites() {
        var done = job(ReportFormat.PDF);
        when(done.status()).thenReturn(ReportStatus.DONE);
        when(done.createdAt()).thenReturn(OffsetDateTime.parse("2026-11-11T10:00:00+09:00"));
        when(nativeExports.get(corp.toNative(), 71)).thenReturn(done);
        when(nativeExports.list(corp.toNative(), 101L)).thenReturn(List.of(done));
        var file = new ReportExportService.ExportFile(new byte[]{1, 2}, "Terre_TNFD_71.pdf", "application/pdf");
        when(nativeExports.download(corp.toNative(), 71)).thenReturn(file);
        when(store.snapshot(71)).thenReturn(Map.of("scope", Map.of("type", "ORGANIZATION")));

        assertThat(service.status(corp, 71).status()).isEqualTo("DONE");
        assertThat(service.list(corp, 101L)).hasSize(1);
        assertThat(service.file(corp, 71).content()).containsExactly(1, 2);
        assertThat(service.file(corp, 71).fileName()).isEqualTo("Terre_TNFD_71_기업전체.pdf");
        verifyNoInteractions(sites, reports, worker, executor);
    }

    private static ExportRequest request(String format, Long mapSiteId, Long scopeSiteId) {
        return new ExportRequest("TNFD", format, mapSiteId, null, scopeSiteId);
    }

    private static ExportJob job(ReportFormat format) {
        var job = mock(ExportJob.class);
        when(job.id()).thenReturn(71L);
        when(job.format()).thenReturn(format);
        when(job.status()).thenReturn(ReportStatus.QUEUED);
        return job;
    }

    private static void expect(ErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(CustomException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }
}
