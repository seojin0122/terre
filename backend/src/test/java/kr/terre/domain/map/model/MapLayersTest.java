package kr.terre.domain.map.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class MapLayersTest {

    private static final MapLayer PARK = new MapLayer("NATIONAL_PARK", "국립공원", "#123456", true, true,
            "보호지역", "국토교통부(브이월드 제공)", "2026-10-23");

    @Test
    void 같은_공개_레이어와_도형은_같은_변경_번호를_갖는다() {
        assertThat(MapLayers.from(List.of(PARK), "features-1").revision())
                .matches("[0-9a-f]{64}")
                .isEqualTo(MapLayers.from(List.of(PARK), "features-1").revision());
    }

    @Test
    void 레이어_수가_같아도_도형이_바뀌면_변경_번호가_달라진다() {
        assertThat(MapLayers.from(List.of(PARK), "features-2").revision())
                .isNotEqualTo(MapLayers.from(List.of(PARK), "features-1").revision());
    }

    @ParameterizedTest
    @MethodSource("changedLayers")
    void 공개_속성이_바뀌면_변경_번호가_달라진다(MapLayer changed) {
        assertThat(MapLayers.from(List.of(changed), "features-1").revision())
                .isNotEqualTo(MapLayers.from(List.of(PARK), "features-1").revision());
    }

    static Stream<MapLayer> changedLayers() {
        return Stream.of(
                new MapLayer("NATIONAL_PARK_3KM", PARK.name(), PARK.color(), true, true,
                        PARK.sensitiveType(), PARK.source(), PARK.refDate()),
                new MapLayer(PARK.code(), "공원 경계", PARK.color(), true, true,
                        PARK.sensitiveType(), PARK.source(), PARK.refDate()),
                new MapLayer(PARK.code(), PARK.name(), "#654321", true, true,
                        PARK.sensitiveType(), PARK.source(), PARK.refDate()),
                new MapLayer(PARK.code(), PARK.name(), PARK.color(), false, true,
                        PARK.sensitiveType(), PARK.source(), PARK.refDate()),
                new MapLayer(PARK.code(), PARK.name(), PARK.color(), true, false,
                        PARK.sensitiveType(), PARK.source(), PARK.refDate()),
                new MapLayer(PARK.code(), PARK.name(), PARK.color(), true, true,
                        null, PARK.source(), PARK.refDate()),
                new MapLayer(PARK.code(), PARK.name(), PARK.color(), true, true,
                        PARK.sensitiveType(), "국립공원공단", PARK.refDate()),
                new MapLayer(PARK.code(), PARK.name(), PARK.color(), true, true,
                        PARK.sensitiveType(), PARK.source(), "2026-10-22"));
    }

    @Test
    void 공개_목록과_표시_순서가_바뀌면_변경_번호가_달라진다() {
        MapLayer buffer = new MapLayer("NATIONAL_PARK_3KM", "국립공원 주변 3km", "#123456", true,
                false, null, "국립공원공단", null);
        String revision = MapLayers.from(List.of(PARK, buffer), "features-1").revision();

        assertThat(MapLayers.from(List.of(buffer, PARK), "features-1").revision()).isNotEqualTo(revision);
        assertThat(MapLayers.from(List.of(buffer), "features-1").revision()).isNotEqualTo(revision);
        assertThat(buffer.dashed()).isTrue();
        assertThat(PARK.dashed()).isFalse();
    }

    @Test
    void 없는_값과_빈_글자와_필드_경계를_구별한다() {
        MapLayer missing = new MapLayer("A", "BC", "#123456", true, false, null, null, null);
        MapLayer empty = new MapLayer("A", "BC", "#123456", true, false, "", null, null);
        MapLayer boundary = new MapLayer("AB", "C", "#123456", true, false, null, null, null);
        String revision = MapLayers.from(List.of(missing), "features-1").revision();

        assertThat(MapLayers.from(List.of(empty), "features-1").revision()).isNotEqualTo(revision);
        assertThat(MapLayers.from(List.of(boundary), "features-1").revision()).isNotEqualTo(revision);
    }
}
