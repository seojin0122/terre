package kr.terre.domain.disclosure.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.List;
import kr.terre.domain.disclosure.infrastructure.entity.IndicatorEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IndicatorRepositoryPreparationTest {

	@Mock IndicatorJpaRepository repository;

	@Test
	void 준비_안내는_저장된_원본_메타와_기존_요약_대체값을_함께_읽는다() {
		IndicatorEntity entity = IndicatorEntity.builder().id(3L).frameworkCode("TNFD").code("S-D")
				.name("사업장 위치").evidenceRule("map").requiredData("사업장 좌표와 주변 보호지역")
				.supplyChannel("Terre 위치 분석").mvpScope("MVP · 지도").build();
		when(repository.findByFrameworkCodeAndActiveTrueOrderBySortAscIdAsc("TNFD")).thenReturn(List.of(entity));

		var row = new IndicatorRepositoryAdapter(repository).findAllActiveByFramework("TNFD").get(0);

		assertThat(row.guide()).isEqualTo("사업장 좌표와 주변 보호지역");
		assertThat(row.supplyChannel()).isEqualTo("Terre 위치 분석");
		assertThat(row.mvpScope()).isEqualTo("MVP · 지도");
		assertThat(row.evidenceRule()).isEqualTo("map");
		assertThat(row.siteScoped()).isFalse();
	}
}
