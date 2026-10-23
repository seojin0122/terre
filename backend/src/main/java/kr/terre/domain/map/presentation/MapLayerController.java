package kr.terre.domain.map.presentation;

import kr.terre.domain.map.application.MapLayerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/layers")
@RequiredArgsConstructor
public class MapLayerController {

    private final MapLayerService layers;

    /** 레이어 변경 번호를 매번 확인해 이전 도형 타일을 재사용하지 않게 한다. */
    @GetMapping
    public ResponseEntity<MapLayersResponse> layers() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(MapLayersResponse.from(layers.getPublicLayers()));
    }
}
