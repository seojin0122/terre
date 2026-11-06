package kr.terre.domain.report.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.report.application.ReportExportService;
import kr.terre.domain.report.application.ReportExportWorker;
import kr.terre.domain.report.infrastructure.export.ReportXlsxWriter;
import kr.terre.domain.report.model.ReportExportStore;
import kr.terre.domain.report.model.ReportFileStorage;
import kr.terre.domain.report.model.ReportFormat;
import kr.terre.domain.report.model.ReportSnapshotSource;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** 수집기를 누락한 최소 구성에서도 기동하되, 생성은 준비 중으로 거절하는 방어 경계를 검사한다. */
class ReportExportWiringTest {
    @Test
    void PDF작성기를_등록하지_않은_최소구성만_형식준비중으로_거절한다() {
        var organizations = mock(OrganizationService.class);
        when(organizations.nameOf(1)).thenReturn(Optional.of("합성 기업"));
        var access = mock(IssueAccessService.class);
        when(access.context(new Actor(1, MemberRole.CORP, 1L))).thenReturn(
                new IssueAccessService.Context(false, "FREE", false, "AVAILABLE", List.of(), 0));
        new ApplicationContextRunner()
                .withUserConfiguration(ReportExportConfiguration.class, ReportExportWorker.class,
                        ReportExportService.class, ReportXlsxWriter.class)
                .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
                .withBean(ReportExportStore.class, () -> mock(ReportExportStore.class))
                .withBean(ReportFileStorage.class, () -> mock(ReportFileStorage.class))
                .withBean(ReportSnapshotSource.class, () -> mock(ReportSnapshotSource.class))
                .withBean(OrganizationService.class, () -> organizations)
                .withBean(SiteAccess.class, () -> mock(SiteAccess.class))
                .withBean(IssueAccessService.class, () -> access)
                .withBean(kr.terre.domain.evidence.application.MaterialAccessService.class,
                        () -> mock(kr.terre.domain.evidence.application.MaterialAccessService.class))
                .withBean(ObjectMapper.class, () -> JsonMapper.builder().build())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    try {
                        context.getBean(ReportExportService.class).create(new Actor(1, MemberRole.CORP, 1L),
                                null, ReportFormat.PDF, "TNFD", null);
                        throw new AssertionError("PDF 작성기 없이 정상 생성해서는 안 됩니다.");
                    } catch (CustomException ex) {
                        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.REPORT_EXPORT_FORMAT_NOT_READY);
                    }
                });
    }

    @Test
    void 수집기가_누락된_최소_구성은_기동하고_준비중으로_거절한다() {
        var organizations = mock(OrganizationService.class);
        when(organizations.nameOf(1)).thenReturn(Optional.of("합성 기업"));
        var access = mock(IssueAccessService.class);
        when(access.context(new Actor(1, MemberRole.CORP, 1L))).thenReturn(
                new IssueAccessService.Context(false, "FREE", false, "AVAILABLE", List.of(), 0));
        new ApplicationContextRunner()
                .withUserConfiguration(ReportExportConfiguration.class, ReportExportWorker.class,
                        ReportExportService.class, ReportXlsxWriter.class)
                .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
                .withBean(ReportExportStore.class, () -> mock(ReportExportStore.class))
                .withBean(ReportFileStorage.class, () -> mock(ReportFileStorage.class))
                .withBean(OrganizationService.class, () -> organizations)
                .withBean(SiteAccess.class, () -> mock(SiteAccess.class))
                .withBean(IssueAccessService.class, () -> access)
                .withBean(kr.terre.domain.evidence.application.MaterialAccessService.class,
                        () -> mock(kr.terre.domain.evidence.application.MaterialAccessService.class))
                .withBean(ObjectMapper.class, () -> JsonMapper.builder().build())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    try {
                        context.getBean(ReportExportService.class).create(new Actor(1, MemberRole.CORP, 1L),
                                null, ReportFormat.XLSX, "TNFD", null);
                        throw new AssertionError("수집기 없이 정상 보고서를 생성해서는 안 됩니다.");
                    } catch (CustomException ex) {
                        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.REPORT_EXPORT_SOURCE_NOT_READY);
                    }
                });
    }
}
