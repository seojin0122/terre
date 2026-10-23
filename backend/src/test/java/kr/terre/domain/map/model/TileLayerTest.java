package kr.terre.domain.map.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class TileLayerTest {

	@Test
	void 공개_레이어_세_개만_찾을_수_있다() {
		assertThat(TileLayer.fromId("protected")).isEqualTo(TileLayer.PROTECTED);
		assertThat(TileLayer.fromId("sgg")).isEqualTo(TileLayer.SGG);
		assertThat(TileLayer.fromId("emd")).isEqualTo(TileLayer.EMD);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "PROTECTED", "sido", "protected_area", "sgg; SELECT 1" })
	void 정해지지_않은_레이어는_거절한다(String id) {
		assertThatThrownBy(() -> TileLayer.fromId(id)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 읍면동은_9단계부터_표시한다() {
		assertThat(TileLayer.EMD.visibleAt(new TileCoords(8, 0, 0))).isFalse();
		assertThat(TileLayer.EMD.visibleAt(new TileCoords(9, 0, 0))).isTrue();
		assertThat(TileLayer.SGG.visibleAt(new TileCoords(0, 0, 0))).isTrue();
		assertThat(TileLayer.PROTECTED.visibleAt(new TileCoords(0, 0, 0))).isTrue();
	}

	@Test
	void 공개_여부가_바뀔_수_있는_보호지역은_저장하지_않는다() {
		assertThat(TileLayer.PROTECTED.cacheable()).isFalse();
		assertThat(TileLayer.SGG.cacheable()).isTrue();
		assertThat(TileLayer.EMD.cacheable()).isTrue();
	}
}
