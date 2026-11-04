package kr.terre.domain.reference.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import java.util.ArrayList;
import java.util.List;
import kr.terre.domain.reference.model.DataSourceReference;
import kr.terre.domain.reference.model.DataSourceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DataSourceQueryServiceTest {
    @Mock DataSourceRepository repository;
    @InjectMocks DataSourceQueryService service;

    @Test
    void 저장된_제공기관과_이용조건과_기준일_표현을_정렬_순서대로_보존한다() {
        given(repository.findAllOrdered()).willReturn(List.of(
                new DataSourceReference("BOUNDARY", "합성 경계", "합성 기관", "CC BY 4.0", "2025년판",
                        "행정경계", "https://example.invalid/boundary", 1),
                new DataSourceReference("SPECIES", "합성 종 목록", "합성 제공자", "공공누리 1유형", null,
                        "국명·분류", null, 2)));

        var sources = service.all();

        assertThat(sources).containsExactly(
                new DataSourceQueryService.Source("BOUNDARY", "합성 경계", "합성 기관", "CC BY 4.0", "2025년판",
                        "행정경계", "https://example.invalid/boundary", 1),
                new DataSourceQueryService.Source("SPECIES", "합성 종 목록", "합성 제공자", "공공누리 1유형", null,
                        "국명·분류", null, 2));
    }

    @Test
    void 반환_목록은_바꿀_수_없고_저장소의_가변_목록을_뒤에_바꿔도_독립적이다() {
        var stored = new ArrayList<DataSourceReference>();
        stored.add(new DataSourceReference("A", "합성 자료", "제공자", "조건", null, "참고", null, 0));
        given(repository.findAllOrdered()).willReturn(stored);

        var sources = service.all();
        stored.clear();

        assertThat(sources).hasSize(1);
        assertThatThrownBy(() -> sources.clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void 출처가_없으면_빈_불변_목록을_반환한다() {
        given(repository.findAllOrdered()).willReturn(List.of());

        var sources = service.all();

        assertThat(sources).isEmpty();
        assertThatThrownBy(() -> sources.add(null)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void 조회_실패를_정상_빈_출처로_바꾸지_않는다() {
        given(repository.findAllOrdered()).willThrow(new IllegalStateException("합성 저장소 실패"));

        assertThatThrownBy(() -> service.all()).isInstanceOf(IllegalStateException.class);
    }
}
