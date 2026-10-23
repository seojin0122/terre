package kr.terre.domain.map.presentation;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import kr.terre.domain.map.application.MapLayerService;
import kr.terre.domain.map.model.MapLayer;
import kr.terre.domain.map.model.MapLayers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
class MapLayerControllerTest {

    @Mock
    MapLayerService layers;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new MapLayerController(layers)).build();
    }

    @Test
    void 공개_레이어의_지도_필드만_캐시하지_않는_응답으로_보낸다() throws Exception {
        MapLayer park = new MapLayer("NATIONAL_PARK", "국립공원", "#123456", true, true, "보호지역",
                "국토교통부(브이월드 제공) · 브이월드 국립공원", "2026-10-23");
        MapLayer buffer = new MapLayer("NATIONAL_PARK_3KM", "국립공원 주변 3km", "#654321", false,
                false, null, "국립공원공단 · 공원 주변 3km 참고 범위", null);
        given(layers.getPublicLayers()).willReturn(MapLayers.from(List.of(park, buffer), "features-1"));

        mvc.perform(get("/api/v1/layers"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(jsonPath("$.revision", matchesPattern("[0-9a-f]{64}")))
                .andExpect(jsonPath("$.layers", hasSize(2)))
                .andExpect(jsonPath("$.layers[0]", aMapWithSize(9)))
                .andExpect(jsonPath("$.layers[0].code").value("NATIONAL_PARK"))
                .andExpect(jsonPath("$.layers[0].name").value("국립공원"))
                .andExpect(jsonPath("$.layers[0].color").value("#123456"))
                .andExpect(jsonPath("$.layers[0].defaultOn").value(true))
                .andExpect(jsonPath("$.layers[0].sensitiveArea").value(true))
                .andExpect(jsonPath("$.layers[0].sensitiveType").value("보호지역"))
                .andExpect(jsonPath("$.layers[0].source").value(park.source()))
                .andExpect(jsonPath("$.layers[0].refDate").value("2026-10-23"))
                .andExpect(jsonPath("$.layers[0].dashed").value(false))
                .andExpect(jsonPath("$.layers[1]", aMapWithSize(9)))
                .andExpect(jsonPath("$.layers[1].sensitiveType", nullValue()))
                .andExpect(jsonPath("$.layers[1].refDate", nullValue()))
                .andExpect(jsonPath("$.layers[1].dashed").value(true));
    }

    @Test
    void 공개_레이어가_없어도_변경_번호와_빈_목록을_보낸다() throws Exception {
        given(layers.getPublicLayers()).willReturn(MapLayers.from(List.of(), "empty"));

        mvc.perform(get("/api/v1/layers"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.revision", matchesPattern("[0-9a-f]{64}")))
                .andExpect(jsonPath("$.layers", hasSize(0)));
    }
}
