package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HexSettingsTest {
    private Map<String,String> defaults() {
        return new HashMap<>(Map.of("hex.resolution","9","hex.species_grid_km","6","hex.near_km","1","hex.radius_km","5",
                "hex.distance_bands_km","1,3,5","priority.first_min","10","priority.check_min","5",
                "priority.no_location.first_min","4","priority.no_location.check_min","3"));
    }
    @Test void 운영설정과_오름차순_고유구간_빈구간대체를_적용한다() {
        var values=defaults(); values.put("hex.distance_bands_km","5,1,3,1,-1");
        assertThat(HexSettings.from(values).bandsKm()).isEqualTo(List.of(1d,3d,5d));
        values.put("hex.distance_bands_km","");values.put("hex.near_km","2");
        assertThat(HexSettings.from(values).bandsKm()).isEqualTo(List.of(2d));
    }
    @Test void 누락_무한대_비정수해상도_잘못된_격자를_조용히0으로_바꾸지않는다() {
        for(var change:List.of(Map.entry("hex.resolution","9.5"),Map.entry("hex.radius_km","NaN"),
                Map.entry("hex.species_grid_km","0"),Map.entry("hex.distance_bands_km","Infinity"))) {
            var values=defaults();values.put(change.getKey(),change.getValue());
            assertThatThrownBy(()->HexSettings.from(values)).isInstanceOf(IllegalStateException.class);
        }
        var missing=defaults();missing.remove("hex.near_km");
        assertThatThrownBy(()->HexSettings.from(missing)).isInstanceOf(IllegalStateException.class);
    }
}
