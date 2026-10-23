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
				.andExpect(header().string("Cache-Control", "no-store"));
	}

	@Test
	void 행정경계_타일은_한_시간_공개_저장을_허용한다() throws Exception {
		byte[] data = { 10, 4, 5 };
		given(tiles.mvt(TileLayer.SGG, new TileCoords(9, 436, 198))).willReturn(data);

		mvc.perform(get("/api/v1/tiles/sgg/9/436/198.mvt"))
				.andExpect(status().isOk())
				.andExpect(content().contentType("application/vnd.mapbox-vector-tile"))
				.andExpect(content().bytes(data))
				.andExpect(header().string("Cache-Control", "max-age=3600, public"));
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
