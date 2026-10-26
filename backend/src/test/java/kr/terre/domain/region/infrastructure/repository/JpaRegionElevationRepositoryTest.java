package kr.terre.domain.region.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.math.BigDecimal;
import java.util.List;
import kr.terre.domain.region.infrastructure.entity.RegionElevationEntity;
import kr.terre.domain.region.model.RegionElevation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class JpaRegionElevationRepositoryTest {

	@Mock
	RegionElevationJpaRepository jpa;

	@InjectMocks
	JpaRegionElevationRepository repository;

	@Test
	void 음수와_평균_0의_소수_자릿수와_칸_수와_출처를_그대로_보존한다() {
		BigDecimal min = new BigDecimal("-12.50");
		BigDecimal max = new BigDecimal("12.50");
		BigDecimal mean = new BigDecimal("0.0");
		RegionElevationEntity entity = RegionElevationEntity.builder()
				.regionCode("A").minM(min).maxM(max).meanM(mean)
				.cells(Integer.MAX_VALUE).source("원본 출처").build();
		given(jpa.findAllById(List.of("A"))).willReturn(List.of(entity));

		assertThat(repository.findByRegionCodes(List.of("A"))).containsExactly(
				new RegionElevation("A", min, max, mean, Integer.MAX_VALUE, "원본 출처"));
	}

	@Test
	void 수치가_null인_0칸_행도_생략하지_않는다() {
		RegionElevationEntity entity = RegionElevationEntity.builder()
				.regionCode("A").cells(0).source("계산한 출처").build();
		given(jpa.findAllById(List.of("A"))).willReturn(List.of(entity));

		assertThat(repository.findByRegionCodes(List.of("A"))).containsExactly(
				new RegionElevation("A", null, null, null, 0, "계산한 출처"));
	}

	@Test
	void 수치_일부가_null이어도_나머지_값을_그대로_반환한다() {
		BigDecimal max = new BigDecimal("12.0");
		RegionElevationEntity entity = RegionElevationEntity.builder()
				.regionCode("A").maxM(max).cells(3).source("저장된 출처").build();
		given(jpa.findAllById(List.of("A"))).willReturn(List.of(entity));

		assertThat(repository.findByRegionCodes(List.of("A"))).containsExactly(
				new RegionElevation("A", null, max, null, 3, "저장된 출처"));
	}

	@Test
	void 중복_코드는_한_번만_조회하고_없는_행은_생략한다() {
		RegionElevationEntity entity = RegionElevationEntity.builder()
				.regionCode("A").cells(0).source("출처").build();
		given(jpa.findAllById(List.of("A", "MISSING"))).willReturn(List.of(entity));

		assertThat(repository.findByRegionCodes(List.of("A", "MISSING", "A"))).containsExactly(
				new RegionElevation("A", null, null, null, 0, "출처"));
		verify(jpa).findAllById(List.of("A", "MISSING"));
	}

	@Test
	void 빈_코드_목록은_DB를_조회하지_않는다() {
		assertThat(repository.findByRegionCodes(List.of())).isEmpty();
		verifyNoInteractions(jpa);
	}
}
