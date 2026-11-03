package kr.terre.domain.map.presentation;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import kr.terre.domain.map.application.DemTileService;
import kr.terre.domain.map.model.DemTile;
import kr.terre.domain.map.model.ElevationSource;
import kr.terre.domain.map.model.ElevationSourceException;
import kr.terre.domain.map.model.TileCoords;
import kr.terre.global.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DemTileApiTest {

	ElevationSource elevations;
	MockMvc mvc;

	@BeforeEach
	void setUp() {
		elevations = mock(ElevationSource.class);
		mvc = MockMvcBuilders.standaloneSetup(new DemTileController(new DemTileService(elevations)))
				.setControllerAdvice(new GlobalExceptionHandler()).build();
	}

	@Test
	void 실제_고도_타일은_PNG_바이트와_재검증_캐시를_준다() throws Exception {
		byte[] data = { 1, 2, 3 };
		given(elevations.tile(new TileCoords(12, 4095, 4095))).willReturn(new DemTile(data, true));

		mvc.perform(get("/api/v1/tiles/dem/12/4095/4095.png"))
				.andExpect(status().isOk())
				.andExpect(content().contentType("image/png"))
				.andExpect(content().bytes(data))
				.andExpect(header().string("Cache-Control", "no-cache, public"))
				.andExpect(header().exists("ETag"))
				.andExpect(header().string("X-Terre-DEM", "data"));
	}

	@Test
	void 누락_타일은_PNG로_응답하되_캐시하지_않고_누락을_알린다() throws Exception {
		byte[] data = { 4, 5, 6 };
		given(elevations.tile(new TileCoords(0, 0, 0))).willReturn(new DemTile(data, false));

		mvc.perform(get("/api/v1/tiles/dem/0/0/0.png"))
				.andExpect(status().isOk())
				.andExpect(content().contentType("image/png"))
				.andExpect(content().bytes(data))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().doesNotExist("ETag"))
				.andExpect(header().string("X-Terre-DEM", "missing"));
	}

	@Test
	void 같은_PNG는_304이고_파일_교체나_삭제_후에는_현재_응답을_보낸다() throws Exception {
		String path = "/api/v1/tiles/dem/0/0/0.png";
		given(elevations.tile(new TileCoords(0, 0, 0))).willReturn(new DemTile(new byte[] { 1, 2, 3 }, true));
		String etag = mvc.perform(get(path)).andReturn().getResponse().getHeader("ETag");
		mvc.perform(get(path).header("If-None-Match", etag))
				.andExpect(status().isNotModified()).andExpect(content().bytes(new byte[0]))
				.andExpect(header().string("Cache-Control", "no-cache, public"))
				.andExpect(header().string("X-Terre-DEM", "data"));

		given(elevations.tile(new TileCoords(0, 0, 0))).willReturn(new DemTile(new byte[] { 4, 5, 6 }, true));
		mvc.perform(get(path).header("If-None-Match", etag))
				.andExpect(status().isOk()).andExpect(content().bytes(new byte[] { 4, 5, 6 }))
				.andExpect(header().string("ETag", org.hamcrest.Matchers.not(etag)));

		given(elevations.tile(new TileCoords(0, 0, 0))).willReturn(new DemTile(new byte[] { 0 }, false));
		mvc.perform(get(path).header("If-None-Match", etag))
				.andExpect(status().isOk()).andExpect(content().bytes(new byte[] { 0 }))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().doesNotExist("ETag"))
				.andExpect(header().string("X-Terre-DEM", "missing"));
	}

	@Test
	void 누락_타일에_파일이_공급되면_조건부_요청에도_실제_자료를_보낸다() throws Exception {
		String path = "/api/v1/tiles/dem/0/0/0.png";
		given(elevations.tile(new TileCoords(0, 0, 0))).willReturn(new DemTile(new byte[] { 0 }, false));
		mvc.perform(get(path).header("If-None-Match", "*"))
				.andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
		given(elevations.tile(new TileCoords(0, 0, 0))).willReturn(new DemTile(new byte[] { 1, 2, 3 }, true));
		mvc.perform(get(path))
				.andExpect(status().isOk()).andExpect(content().bytes(new byte[] { 1, 2, 3 }))
				.andExpect(header().string("X-Terre-DEM", "data"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "-1/0/0", "13/0/0", "0/1/0", "12/4096/0", "12/0/4096", "12/0/-1",
			"nope/0/0", "0/1.5/0", "0/0/abc", "0/2147483648/0", "0/0/-2147483649" })
	void 잘못된_좌표는_공통_404로_답하고_파일을_읽지_않는다(String coords) throws Exception {
		mvc.perform(get("/api/v1/tiles/dem/" + coords + ".png"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("MAP_TILE_NOT_FOUND"));
		verifyNoInteractions(elevations);
	}

	@Test
	void 파일_장애는_고정_503_본문으로_답하고_자료_응답_헤더는_붙이지_않는다() throws Exception {
		given(elevations.tile(new TileCoords(0, 0, 0)))
				.willThrow(new ElevationSourceException(new IOException("출력금지_시험경로")));

		mvc.perform(get("/api/v1/tiles/dem/0/0/0.png"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
				.andExpect(jsonPath("$.message").value("잠시 뒤에 다시 시도해 주세요."))
				.andExpect(header().doesNotExist("X-Terre-DEM"));
	}
}
