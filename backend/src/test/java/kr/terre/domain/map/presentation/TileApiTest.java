package kr.terre.domain.map.presentation;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kr.terre.domain.map.application.TileService;
import kr.terre.domain.map.model.TileCoords;
import kr.terre.domain.map.model.TileLayer;
import kr.terre.domain.map.model.TileRepository;
import kr.terre.global.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TileApiTest {

	TileRepository tiles;
	MockMvc mvc;

	@BeforeEach
	void setUp() {
		tiles = mock(TileRepository.class);
		mvc = MockMvcBuilders.standaloneSetup(new TileController(new TileService(tiles)))
				.setControllerAdvice(new GlobalExceptionHandler()).build();
	}

	@Test
	void 보호지역은_MVT_바이트와_no_store를_준다() throws Exception {
		byte[] data = { 10, 2, 3 };
		given(tiles.mvt(TileLayer.PROTECTED, new TileCoords(9, 436, 198))).willReturn(data);

		mvc.perform(get("/api/v1/tiles/protected/9/436/198.mvt"))
				.andExpect(status().isOk())
				.andExpect(content().contentType("application/vnd.mapbox-vector-tile"))
				.andExpect(content().bytes(data))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().doesNotExist("ETag"));
	}

	@Test
	void 행정경계_타일은_재검증할_수_있는_공개_저장을_허용한다() throws Exception {
		byte[] data = { 10, 4, 5 };
		given(tiles.mvt(TileLayer.SGG, new TileCoords(9, 436, 198))).willReturn(data);

		mvc.perform(get("/api/v1/tiles/sgg/9/436/198.mvt"))
				.andExpect(status().isOk())
				.andExpect(content().contentType("application/vnd.mapbox-vector-tile"))
				.andExpect(content().bytes(data))
				.andExpect(header().string("Cache-Control", "no-cache, public"))
				.andExpect(header().exists("ETag"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "sgg", "emd" })
	void 같은_타일은_304로_재사용하고_같은_주소의_새_자료는_즉시_200으로_보낸다(String layer) throws Exception {
		String path = "/api/v1/tiles/" + layer + "/9/436/198.mvt";
		given(tiles.mvt(TileLayer.fromId(layer), new TileCoords(9, 436, 198)))
				.willReturn(new byte[] { 10, 2, 3 });
		String etag = mvc.perform(get(path)).andReturn().getResponse().getHeader("ETag");

		mvc.perform(get(path).header("If-None-Match", etag))
				.andExpect(status().isNotModified())
				.andExpect(content().bytes(new byte[0]))
				.andExpect(header().string("Cache-Control", "no-cache, public"))
				.andExpect(header().string("ETag", etag));
		// Nginx gzip 응답의 약한 ETag도 같은 표현으로 재검증할 수 있어야 한다.
		mvc.perform(get(path).header("If-None-Match", "W/" + etag))
				.andExpect(status().isNotModified());

		byte[] changed = { 10, 5, 6 };
		given(tiles.mvt(TileLayer.fromId(layer), new TileCoords(9, 436, 198))).willReturn(changed);
		mvc.perform(get(path).queryParam("v", "old-version").header("If-None-Match", etag))
				.andExpect(status().isOk()).andExpect(content().bytes(changed))
				.andExpect(header().string("ETag", org.hamcrest.Matchers.not(etag)));
	}

	@Test
	void 빈_행정경계_타일에_자료가_생기면_기존_ETag로_304를_보내지_않는다() throws Exception {
		String path = "/api/v1/tiles/sgg/9/436/198.mvt";
		String etag = mvc.perform(get(path)).andReturn().getResponse().getHeader("ETag");
		given(tiles.mvt(TileLayer.SGG, new TileCoords(9, 436, 198))).willReturn(new byte[] { 10, 3 });
		mvc.perform(get(path).header("If-None-Match", etag))
				.andExpect(status().isOk()).andExpect(content().bytes(new byte[] { 10, 3 }));
	}

	@Test
	void 보호지역은_조건부_요청에도_현재_본문을_보내고_저장하지_않는다() throws Exception {
		given(tiles.mvt(TileLayer.PROTECTED, new TileCoords(9, 436, 198))).willReturn(new byte[] { 10, 3 });
		mvc.perform(get("/api/v1/tiles/protected/9/436/198.mvt").header("If-None-Match", "*"))
				.andExpect(status().isOk()).andExpect(content().bytes(new byte[] { 10, 3 }))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().doesNotExist("ETag"));
	}

	@Test
	void 피처가_없는_타일도_200과_빈_바이트를_준다() throws Exception {
		mvc.perform(get("/api/v1/tiles/sgg/0/0/0.mvt"))
				.andExpect(status().isOk())
				.andExpect(content().contentType("application/vnd.mapbox-vector-tile"))
				.andExpect(content().bytes(new byte[0]));
	}

	@Test
	void 낮은_확대_단계의_읍면동은_DB없이_200과_빈_바이트를_준다() throws Exception {
		mvc.perform(get("/api/v1/tiles/emd/8/218/99.mvt"))
				.andExpect(status().isOk())
				.andExpect(content().contentType("application/vnd.mapbox-vector-tile"))
				.andExpect(content().bytes(new byte[0]));
		verifyNoInteractions(tiles);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"missing/9/436/198", "SGG/9/436/198", "sgg/19/0/0", "sgg/-1/0/0", "sgg/9/512/0",
			"sgg/9/0/-1", "sgg/0/1/0", "sgg/nope/0/0", "sgg/9/2147483648/0"
	})
	void 없는_레이어나_잘못된_좌표는_공통_404_본문으로_답한다(String path) throws Exception {
		mvc.perform(get("/api/v1/tiles/" + path + ".mvt"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("MAP_TILE_NOT_FOUND"));
		verifyNoInteractions(tiles);
	}
}
