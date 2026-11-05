package kr.terre.domain.reference.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import java.util.List;
import kr.terre.domain.reference.infrastructure.entity.DataSourceEntity;
import kr.terre.domain.reference.model.DataSourceReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class DataSourceRepositoryAdapterTest {
    @Mock DataSourceJpaRepository repository;
    @InjectMocks DataSourceRepositoryAdapter adapter;

    @Test
    void 정렬번호와_코드로_전체를_조회하고_엔티티_대신_순수_값을_돌려준다() {
        var order = Sort.by(Sort.Order.asc("sort"), Sort.Order.asc("code"));
        given(repository.findAll(order)).willReturn(List.of(
                DataSourceEntity.builder().code("A").name("합성 첫 출처").provider("기관 A").license("조건 A")
                        .asOf("2026-01").usedFor("행정경계").url("https://example.invalid/a").sort(1).build(),
                DataSourceEntity.builder().code("B").name("합성 둘째 출처").provider("기관 B").license("조건 B")
                        .usedFor("종 목록").sort(1).build()));

        assertThat(adapter.findAllOrdered()).containsExactly(
                new DataSourceReference("A", "합성 첫 출처", "기관 A", "조건 A", "2026-01", "행정경계", "https://example.invalid/a", 1),
                new DataSourceReference("B", "합성 둘째 출처", "기관 B", "조건 B", null, "종 목록", null, 1));
        verify(repository).findAll(order);
    }
}
