package kr.terre.domain.map.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.IOException;
import kr.terre.domain.map.model.DemTile;
import kr.terre.domain.map.model.ElevationSource;
import kr.terre.domain.map.model.ElevationSourceException;
import kr.terre.domain.map.model.TileCoords;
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
class DemTileServiceTest {

	@Mock
	ElevationSource elevations;
	@InjectMocks
	DemTileService service;

	@ParameterizedTest
	@CsvSource({ "abc, 0, 0", "0, nope, 0", "0, 0, 1.5", "9, 2147483648, 0", "9, 0, -2147483649",
			"-1, 0, 0", "13, 0, 0", "0, 1, 0", "12, 4096, 0", "12, 0, 4096", "12, -1, 0" })
	void 잘못된_좌표는_파일을_읽지_않고_공통_404로_바꾼다(String z, String x, String y) {
		assertThatThrownBy(() -> service.tile(z, x, y)).isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.MAP_TILE_NOT_FOUND);
		verifyNoInteractions(elevations);
	}

	@Test
	void 실제_자료의_바이트와_존재_여부를_그대로_전달한다() {
		DemTile tile = new DemTile(new byte[] { 1, 2, 3 }, true);
		given(elevations.tile(new TileCoords(12, 4095, 4095))).willReturn(tile);

		assertThat(service.tile("12", "4095", "4095")).isSameAs(tile);
	}

	@Test
	void 자료가_없는_타일도_저장소가_채운_결과를_전달한다() {
		DemTile tile = new DemTile(new byte[] { 4, 5, 6 }, false);
		given(elevations.tile(new TileCoords(0, 0, 0))).willReturn(tile);

		assertThat(service.tile("0", "0", "0")).isSameAs(tile);
	}

	@Test
	void 파일_장애는_내부_원인을_노출하지_않는_공통_503으로_바꾼다() {
		given(elevations.tile(new TileCoords(0, 0, 0)))
				.willThrow(new ElevationSourceException(new IOException("출력금지_시험경로")));

		assertThatThrownBy(() -> service.tile("0", "0", "0")).isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.SERVICE_UNAVAILABLE)
				.hasMessage(ErrorCode.SERVICE_UNAVAILABLE.getMessage());
	}
}
