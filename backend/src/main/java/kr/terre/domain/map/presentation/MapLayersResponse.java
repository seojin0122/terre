package kr.terre.domain.map.presentation;

import java.util.List;
import kr.terre.domain.map.model.MapLayer;
import kr.terre.domain.map.model.MapLayers;

/** frontend/src/lib/api.ts 의 MapLayers 응답 계약. */
public record MapLayersResponse(String revision, List<Layer> layers) {

    public static MapLayersResponse from(MapLayers mapLayers) {
        return new MapLayersResponse(mapLayers.revision(), mapLayers.layers().stream().map(Layer::from).toList());
    }

    public record Layer(String code, String name, String color, boolean defaultOn, boolean sensitiveArea,
            String sensitiveType, String source, String refDate, boolean dashed) {

        private static Layer from(MapLayer layer) {
            return new Layer(layer.code(), layer.name(), layer.color(), layer.defaultOn(), layer.sensitiveArea(),
                    layer.sensitiveType(), layer.source(), layer.refDate(), layer.dashed());
        }
    }
}
