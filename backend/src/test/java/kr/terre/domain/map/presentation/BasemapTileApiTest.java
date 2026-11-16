package kr.terre.domain.map.presentation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kr.terre.domain.map.model.BasemapLayer;
import kr.terre.domain.map.model.BasemapSource;
import kr.terre.domain.map.model.BasemapSourceException;
import kr.terre.domain.map.model.TileCoords;
import kr.terre.global.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class BasemapTileApiTest {

	BasemapSource source;
	MockMvc mvc;

	@BeforeEach
	void setUp() {
		source = mock(BasemapSource.class);
		given(source.enabled()).willReturn(true);
		mvc = MockMvcBuilders.standaloneSetup(new BasemapTileController(source))
				.setControllerAdvice(new GlobalExceptionHandler()).build();
	}

	@Test
	void 위성_타일은_JPEG를_그대로_넘기고_서버에_두지_않으며_브라우저에만_하루_캐시한다() throws Exception {
		byte[] jpeg = { (byte) 0xFF, (byte) 0xD8, 1 };
		given(source.tile(BasemapLayer.SATELLITE, new TileCoords(16, 55950, 25930))).willReturn(jpeg);

		mvc.perform(get("/api/v1/tiles/basemap/satellite/16/55950/25930"))
				.andExpect(status().isOk())
				.andExpect(content().contentType("image/jpeg"))
				.andExpect(content().bytes(jpeg))
				.andExpect(header().string("Cache-Control", "max-age=86400, private"));
	}

	@Test
	void 지명_겹침_타일은_PNG로_넘긴다() throws Exception {
		byte[] png = { (byte) 0x89, 'P', 'N', 'G' };
		given(source.tile(BasemapLayer.HYBRID, new TileCoords(10, 872, 405))).willReturn(png);

		mvc.perform(get("/api/v1/tiles/basemap/hybrid/10/872/405"))
				.andExpect(status().isOk())
				.andExpect(content().contentType("image/png"))
				.andExpect(content().bytes(png));
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/v1/tiles/basemap/base/10/872/405", "/api/v1/tiles/basemap/Satellite/10/872/405",
			"/api/v1/tiles/basemap/satellite/19/0/0", "/api/v1/tiles/basemap/satellite/2/4/0",
			"/api/v1/tiles/basemap/satellite/a/0/0", "/api/v1/tiles/basemap/satellite/3/-1/0" })
	void 모르는_레이어나_없는_좌표는_제공처를_부르지_않고_404(String path) throws Exception {
		mvc.perform(get(path)).andExpect(status().isNotFound());
		verify(source, never()).tile(any(), any());
	}

	@Test
	void 인증키가_없으면_404이고_제공처를_부르지_않는다() throws Exception {
		given(source.enabled()).willReturn(false);

		mvc.perform(get("/api/v1/tiles/basemap/satellite/10/872/405")).andExpect(status().isNotFound());
		verify(source, never()).tile(any(), any());
	}

	@Test
	void 제공처가_응답하지_않으면_503() throws Exception {
		given(source.tile(any(), any())).willThrow(new BasemapSourceException("시간 초과"));

		mvc.perform(get("/api/v1/tiles/basemap/satellite/10/872/405")).andExpect(status().isServiceUnavailable());
	}
}
