package kr.terre.domain.site.infrastructure;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.reference.application.IndustryClassificationView;
import kr.terre.domain.reference.application.IndustryQueryService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ReferenceIndustryCatalogTest {
    @Test
    void 공개_조회_한번의_압력_근거와_후보_출처를_함께_옮긴다() {
        var service = mock(IndustryQueryService.class);
        var mapping = new IndustryClassificationView.IndustryMappingView("ISIC Rev.5", "AUTO_MAPPED", "9001", false,
                List.of(new IndustryClassificationView.Candidate("9001", "새 후보")),
                new IndustryClassificationView.Provenance(7, "B 자료", "b".repeat(64), Map.of("isic", "ISIC Rev.5")));
        when(service.classificationOf("01110")).thenReturn(Optional.of(new IndustryClassificationView(
                List.of(new IndustryClassificationView.Isic("0111", "이전 근거")), mapping)));

        var result = new ReferenceIndustryCatalog(service).classificationOf("01110").orElseThrow();

        assertThat(result.pressureIsics()).extracting(isic -> isic.code()).containsExactly("0111");
        assertThat(result.industryMapping().candidates()).extracting(candidate -> candidate.code()).containsExactly("9001");
        assertThat(result.industryMapping().provenance().versionId()).isEqualTo(7);
        assertThat(result.industryMapping().provenance().fileSha256()).isEqualTo("b".repeat(64));
        verify(service).classificationOf("01110");
        verifyNoMoreInteractions(service);
    }

    @Test
    void 업종을_찾지_못하면_다른_자료를_보충하지_않는다() {
        var service = mock(IndustryQueryService.class);
        assertThat(new ReferenceIndustryCatalog(service).classificationOf("UNKNOWN")).isEmpty();
    }
}
