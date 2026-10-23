package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import kr.terre.domain.disclosure.model.DisclosureCatalogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ApplyDisclosureCatalogServiceTest {
    @Mock
    DisclosureCatalogRepository repository;

    @Test
    void 공시_시트가_비어_있으면_기존_지표를_바꾸지_않는다() {
        var service = new ApplyDisclosureCatalogService(repository);
        assertThat(service.apply(List.of(), "test", "v1", null)).isZero();
        verifyNoInteractions(repository);
    }

    @Test
    void 공시_도메인의_저장소로_검증된_항목과_버전_정보를_전달한다() {
        var indicators = List.of(new DisclosureIndicatorInput("TNFD", "TEST-1", "시험 지표", "Strategy A",
                null, null, null, null, "CORP_INPUT", null, "text", null, null, null, 1));
        var refDate = LocalDate.of(2026, 10, 23);
        when(repository.apply(indicators.stream().map(DisclosureIndicatorInput::toModel).toList(), "test", "v1", refDate)).thenReturn(1);
        assertThat(new ApplyDisclosureCatalogService(repository).apply(indicators, "test", "v1", refDate)).isEqualTo(1);
    }
}
