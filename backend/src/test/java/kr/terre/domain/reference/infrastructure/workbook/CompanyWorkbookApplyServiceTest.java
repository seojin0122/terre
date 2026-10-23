package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayInputStream;
import java.util.Map;
import kr.terre.domain.disclosure.application.ApplyDisclosureCatalogService;
import kr.terre.domain.reference.application.ApplyCompanyWorkbookService;
import kr.terre.domain.reference.application.ValidateCompanyWorkbookService;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CompanyWorkbookApplyServiceTest {
    private final CompanyWorkbookApplyRepository repository = mock(CompanyWorkbookApplyRepository.class);
    private final ApplyDisclosureCatalogService disclosure = mock(ApplyDisclosureCatalogService.class);
    private final ApplyCompanyWorkbookService service = new ApplyCompanyWorkbookService(repository, disclosure);
    private final String sha = "a".repeat(64);

    private WorkbookValidationResult workbook() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            return new ValidateCompanyWorkbookService(new PoiCompanyWorkbookReader())
                    .validate(new ByteArrayInputStream(WorkbookFixtures.bytes(workbook)));
        }
    }

    @Test
    void 공시까지_저장한_다음에만_버전을_활성화한다() throws Exception {
        var validation = workbook();
        var versions = Map.of("INDUSTRY_PRESSURE", 1L, "ISSUE_ACTIVITY", 2L, "FRAMEWORK_INDICATOR", 3L);
        when(repository.save(any(), eq(sha), anySet())).thenReturn(versions);
        when(disclosure.apply(anyList(), anyString(), any(), any())).thenReturn(validation.data().indicators().size());

        var result = service.apply(validation, sha);

        assertThat(result.applied()).isTrue();
        assertThat(result.versions()).isEqualTo(versions);
        var ordered = inOrder(repository, disclosure);
        ordered.verify(repository).lock();
        ordered.verify(repository).isCurrent(eq(sha), anySet());
        ordered.verify(repository).save(any(), eq(sha), anySet());
        ordered.verify(disclosure).apply(anyList(), eq("회사 대조표(초안)"), any(), any());
        ordered.verify(repository).activate(versions);
    }

    @Test
    void 공시_저장_건수가_다르면_활성화하지_않는다() throws Exception {
        when(repository.save(any(), eq(sha), anySet())).thenReturn(Map.of("INDUSTRY_PRESSURE", 1L));

        assertThatThrownBy(() -> service.apply(workbook(), sha)).isInstanceOf(IllegalStateException.class);

        verify(repository, never()).activate(anyMap());
    }

    @Test
    void 같은_활성_파일은_공시와_기준표를_다시_쓰지_않는다() throws Exception {
        when(repository.isCurrent(eq(sha), anySet())).thenReturn(true);

        assertThat(service.apply(workbook(), sha).applied()).isFalse();

        verify(repository, never()).save(any(), anyString(), anySet());
        verifyNoInteractions(disclosure);
    }
}
