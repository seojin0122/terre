package kr.terre.domain.map.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DemTileTest {

	@ParameterizedTest
	@CsvSource({ "0, 0, 0", "9, 511, 511", "12, 4095, 4095" })
	void 고도_자료의_확대_단계와_좌표_경계를_허용한다(int z, int x, int y) {
		assertThat(DemTile.coordinates(z, x, y)).isEqualTo(new TileCoords(z, x, y));
	}

	@ParameterizedTest
	@CsvSource({ "-1, 0, 0", "13, 0, 0", "18, 0, 0", "32, 0, 0", "2147483647, 0, 0",
			"0, 1, 0", "0, 0, 1", "12, -1, 0", "12, 0, -1", "12, 4096, 0", "12, 0, 4096" })
	void 범위_밖_좌표와_자료_해상도보다_높은_확대_단계는_거절한다(int z, int x, int y) {
		assertThatThrownBy(() -> DemTile.coordinates(z, x, y)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 기존_벡터_타일의_최대_확대_단계는_유지한다() {
		assertThat(new TileCoords(18, 262143, 262143).z()).isEqualTo(18);
	}
}
