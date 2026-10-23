package kr.terre.domain.map.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TileCoordsTest {

	@ParameterizedTest
	@CsvSource({ "0, 0, 0", "9, 511, 511", "18, 262143, 262143" })
	void 확대_단계마다_첫_칸부터_마지막_칸까지_허용한다(int z, int x, int y) {
		assertThatCode(() -> new TileCoords(z, x, y)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource({
			"-1, 0, 0", "19, 0, 0", "32, 0, 0", "2147483647, 0, 0",
			"0, 1, 0", "0, 0, 1", "9, -1, 0", "9, 0, -1",
			"9, 512, 0", "9, 0, 512", "18, 262144, 0", "18, 0, 262144"
	})
	void 좌표가_타일_범위_밖이면_만들_수_없다(int z, int x, int y) {
		assertThatThrownBy(() -> new TileCoords(z, x, y)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 확대_단계가_하나_올라가면_단순화_허용_거리는_절반이_된다() {
		assertThat(new TileCoords(10, 0, 0).simplifyMeters())
				.isEqualTo(new TileCoords(9, 0, 0).simplifyMeters() / 2);
		assertThat(new TileCoords(18, 0, 0).simplifyMeters()).isPositive();
	}
}
