package kr.terre.domain.reference.application;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import kr.terre.domain.disclosure.application.ApplyDisclosureCatalogService;
import kr.terre.domain.reference.infrastructure.workbook.CompanyIndustryMappingFixtures;
import kr.terre.domain.reference.infrastructure.workbook.PoiIndustryMappingWorkbookReader;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import kr.terre.domain.reference.model.IndustryMappingVersion;
import kr.terre.domain.reference.model.IndustryMappingWorkbook;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IndustryMappingActivationTest {
    private final String sha = "a".repeat(64);
    private final CompanyWorkbookApplyRepository repository = mock(CompanyWorkbookApplyRepository.class);
    private final ApplyDisclosureCatalogService disclosure = mock(ApplyDisclosureCatalogService.class);
    private final ApplyCompanyWorkbookService service = new ApplyCompanyWorkbookService(repository, disclosure);

    @Test
    void 새_공식파일은_기존_압력이나_공시가_아닌_매핑_버전만_활성화한다() throws Exception {
        when(repository.mappingIndustryCodes()).thenReturn(Set.of("01110", "35119"));
        when(repository.saveMapping(any(), eq(sha), eq("A 자료"), eq("input.xlsx"), isNull())).thenReturn(4L);

        var result = service.applyMapping(input(), sha, "A 자료", "input.xlsx");

        assertThat(result.applied()).isTrue();
        assertThat(result.versions()).containsExactlyEntriesOf(Map.of("INDUSTRY_MAPPING", 4L));
        verify(repository).activate(Map.of("INDUSTRY_MAPPING", 4L));
        verify(repository, never()).save(any(), anyString(), anySet());
        verifyNoInteractions(disclosure);
    }

    @Test
    void 관리자가_처음_등록한_이력에는_등록자_번호를_전달한다() throws Exception {
        when(repository.mappingIndustryCodes()).thenReturn(Set.of("01110", "35119"));
        when(repository.saveMapping(any(), eq(sha), eq("A 자료"), eq("input.xlsx"), eq(7L))).thenReturn(4L);

        var result = service.applyMapping(input(), sha, "A 자료", "input.xlsx", 7L);

        assertThat(result.applied()).isTrue();
        verify(repository).saveMapping(any(), eq(sha), eq("A 자료"), eq("input.xlsx"), eq(7L));
    }

    @Test
    void 새_파일의_기동_적재는_등록자를_추측하지_않는다() throws Exception {
        when(repository.mappingIndustryCodes()).thenReturn(Set.of("01110", "35119"));
        when(repository.saveMapping(any(), eq(sha), anyString(), isNull(), isNull())).thenReturn(4L);

        assertThat(service.bootstrapMapping(input(), sha).applied()).isTrue();

        verify(repository).saveMapping(any(), eq(sha), anyString(), isNull(), isNull());
    }

    @Test
    void 같은_활성_SHA는_버전번호를_돌려주되_재적용하지_않는다() throws Exception {
        when(repository.mappingIndustryCodes()).thenReturn(Set.of("01110", "35119"));
        when(repository.mappingVersionBySha(sha)).thenReturn(Optional.of(version(4, sha, true, true)));

        var result = service.applyMapping(input(), sha, "바뀐 요청 이름", "other.xlsx", 99L);

        assertThat(result.applied()).isFalse();
        assertThat(result.versions()).containsEntry("INDUSTRY_MAPPING", 4L);
        verify(repository, never()).saveMapping(any(), anyString(), anyString(), any(), any());
        verify(repository, never()).restoreMapping(4);
        verify(repository, never()).activate(any());
    }

    @Test
    void 관리자가_이전_SHA를_적용하면_원래_버전으로_복원한다() throws Exception {
        when(repository.mappingIndustryCodes()).thenReturn(Set.of("01110", "35119"));
        when(repository.mappingVersionBySha(sha)).thenReturn(Optional.of(version(4, sha, false, true)));

        var result = service.applyMapping(input(), sha, "다른 요청 이름", "other.xlsx", 99L);

        assertThat(result.applied()).isTrue();
        assertThat(result.versions()).containsEntry("INDUSTRY_MAPPING", 4L);
        verify(repository).restoreMapping(4);
        verify(repository).activate(Map.of("INDUSTRY_MAPPING", 4L));
        verify(repository, never()).saveMapping(any(), anyString(), any(), any(), any());
    }

    @Test
    void 재기동은_복원_불가능한_옛_A_SHA라도_이미_보았으면_현재_B를_유지한다() throws Exception {
        when(repository.mappingVersions()).thenReturn(List.of(version(7, "b".repeat(64), true, true),
                version(4, sha, false, false)));

        var result = service.bootstrapMapping(input(), sha);

        assertThat(result.applied()).isFalse();
        verify(repository).lock();
        verify(repository, never()).mappingIndustryCodes();
        verify(repository, never()).mappingVersionBySha(anyString());
        verify(repository, never()).saveMapping(any(), anyString(), any(), any(), any());
        verify(repository, never()).restoreMapping(4);
        verify(repository, never()).activate(any());
    }

    @Test
    void 없는_버전과_스냅샷_없는_옛_버전을_구분한다() {
        assertCode(() -> service.activateMapping(99), ErrorCode.INDUSTRY_MAPPING_NOT_FOUND);
        when(repository.mappingVersion(4)).thenReturn(Optional.of(version(4, sha, false, false)));
        assertCode(() -> service.activateMapping(4), ErrorCode.INDUSTRY_MAPPING_CONFLICT);
        verify(repository, never()).restoreMapping(4);
        verify(repository, never()).activate(any());
    }

    @Test
    void 현재_업종과_복원_근거가_맞지_않으면_활성화를_거절한다() {
        when(repository.mappingVersion(4)).thenReturn(Optional.of(version(4, sha, false, true)));
        doThrow(new IllegalStateException("출력금지_근거값")).when(repository).restoreMapping(4);
        assertCode(() -> service.activateMapping(4), ErrorCode.INDUSTRY_MAPPING_CONFLICT);
        verify(repository, never()).activate(any());
    }

    @Test
    void 현재_KSIC_전체와_다른_파일은_새_버전을_만들기_전에_거절한다() throws Exception {
        when(repository.mappingIndustryCodes()).thenReturn(Set.of("01110"));
        var input = input();
        assertCode(() -> service.applyMapping(input, sha), ErrorCode.INDUSTRY_MAPPING_CONFLICT);
        verify(repository, never()).saveMapping(any(), anyString(), any(), any(), any());
    }

    private IndustryMappingWorkbook input() throws Exception {
        return new PoiIndustryMappingWorkbookReader().read(new ByteArrayInputStream(
                CompanyIndustryMappingFixtures.mapping(2, false, false)));
    }

    private IndustryMappingVersion version(long id, String fileSha, boolean active, boolean canActivate) {
        return new IndustryMappingVersion(id, "합성 버전", null, fileSha, Instant.EPOCH, active,
                Map.of(), 3, 2, 3, 1, 1, canActivate);
    }

    private static void assertCode(Runnable operation, ErrorCode expected) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(CustomException.class, error -> {
            assertThat(error.getErrorCode()).isEqualTo(expected);
            assertThat(error).hasNoCause().hasMessageNotContaining("출력금지");
        });
    }
}
