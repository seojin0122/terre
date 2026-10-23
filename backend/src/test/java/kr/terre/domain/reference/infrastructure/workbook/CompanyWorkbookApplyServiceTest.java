package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.Set;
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

    private WorkbookValidationResult workbookWithoutEnergy() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.removeSheetAt(workbook.getSheetIndex("05_발전원(보조)"));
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

        assertThat(service.apply(workbookWithoutEnergy(), sha).applied()).isFalse();

        verify(repository, never()).activeEnergyPressureCodes();
        verify(repository, never()).save(any(), anyString(), anySet());
        verifyNoInteractions(disclosure);
    }

    @Test
    void 발전원_시트를_생략하면_활성_압력_자료를_확인한_뒤_저장한다() throws Exception {
        var validation = workbookWithoutEnergy();
        var versions = Map.of("INDUSTRY_PRESSURE", 1L, "ISSUE_ACTIVITY", 2L, "FRAMEWORK_INDICATOR", 3L);
        var pressures = Set.of("P01", "P02", "P03", "P04", "P05", "P06", "P07",
                "P08", "P09", "P10", "P11", "P12", "P13");
        when(repository.activeEnergyPressureCodes()).thenReturn(Map.of("E01", pressures));
        when(repository.save(any(), eq(sha), anySet())).thenReturn(versions);
        when(disclosure.apply(anyList(), anyString(), any(), any())).thenReturn(validation.data().indicators().size());

        assertThat(service.apply(validation, sha).applied()).isTrue();

        var ordered = inOrder(repository, disclosure);
        ordered.verify(repository).lock();
        ordered.verify(repository).isCurrent(eq(sha), anySet());
        ordered.verify(repository).activeEnergyPressureCodes();
        ordered.verify(repository).save(any(), eq(sha), argThat(sheets -> !sheets.contains("05")));
        ordered.verify(disclosure).apply(anyList(), anyString(), any(), any());
        ordered.verify(repository).activate(versions);
    }

    @Test
    void 승계할_발전원의_압력이_부족하면_기준표와_공시를_저장하지_않는다() throws Exception {
        when(repository.activeEnergyPressureCodes()).thenReturn(Map.of("E01", Set.of("P01")));

        assertThatThrownBy(() -> service.apply(workbookWithoutEnergy(), sha))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("자동 발전원 참조를 승계할 기존 목록과 활성 버전의 압력 자료가 부족합니다");

        verify(repository, never()).save(any(), anyString(), anySet());
        verify(repository, never()).activate(anyMap());
        verifyNoInteractions(disclosure);
    }
}
