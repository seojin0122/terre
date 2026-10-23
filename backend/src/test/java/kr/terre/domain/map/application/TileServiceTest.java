package kr.terre.domain.map.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import kr.terre.domain.map.model.TileCoords;
import kr.terre.domain.map.model.TileLayer;
import kr.terre.domain.map.model.TileRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TileServiceTest {

	@Mock
	TileRepository tiles;
	@InjectMocks
	TileService service;

	@ParameterizedTest
	@CsvSource({ "missing, 9, 0, 0", "sgg, -1, 0, 0", "sgg, 19, 0, 0", "sgg, 9, 512, 0",
			"emd, 8, -1, 0" })
	void 없는_레이어나_잘못된_좌표는_조회하지_않고_404로_바꾼다(String layer, int z, int x, int y) {
		assertThatThrownBy(() -> service.vectorTile(layer, z, x, y)).isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.MAP_TILE_NOT_FOUND);
		verifyNoInteractions(tiles);
	}

	@ParameterizedTest
	@CsvSource({ "abc, 0, 0", "9, 2147483648, 0", "9, 0, -2147483649" })
	void 숫자가_아니거나_정수_범위를_넘는_좌표도_404로_바꾼다(String z, String x, String y) {
		assertThatThrownBy(() -> service.vectorTile("sgg", z, x, y)).isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.MAP_TILE_NOT_FOUND);
		verifyNoInteractions(tiles);
	}

	@Test
	void 낮은_확대_단계의_읍면동은_조회하지_않고_빈_타일을_준다() {
		TileService.VectorTile tile = service.vectorTile("emd", 8, 255, 255);

		assertThat(tile.data()).isEmpty();
		verifyNoInteractions(tiles);
	}

	@Test
	void 읍면동은_9단계부터_조회한다() {
		TileCoords coords = new TileCoords(9, 511, 511);
		byte[] data = { 10, 2, 3 };
		given(tiles.mvt(TileLayer.EMD, coords)).willReturn(data);

		assertThat(service.vectorTile("emd", 9, 511, 511).data()).isEqualTo(data);
		verify(tiles).mvt(TileLayer.EMD, coords);
	}

	@Test
	void DB의_빈_결과는_빈_바이트로_통일한다() {
		given(tiles.mvt(TileLayer.SGG, new TileCoords(0, 0, 0))).willReturn(null);

		assertThat(service.vectorTile("sgg", 0, 0, 0).data()).isEmpty();
	}

	@Test
	void 보호지역은_바이트를_그대로_주고_저장하지_않도록_표시한다() {
		byte[] data = { 10, 4, 5 };
		given(tiles.mvt(TileLayer.PROTECTED, new TileCoords(18, 262143, 262143))).willReturn(data);

		TileService.VectorTile tile = service.vectorTile("protected", 18, 262143, 262143);

		assertThat(tile.data()).isEqualTo(data);
		assertThat(tile.cacheable()).isFalse();
	}
}
