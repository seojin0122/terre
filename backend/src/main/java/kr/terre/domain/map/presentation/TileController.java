package kr.terre.domain.map.presentation;

import java.time.Duration;
import kr.terre.domain.map.application.TileService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 지도 화면에 보이는 벡터 타일을 바이너리로 제공한다. */
@RestController
@RequiredArgsConstructor
public class TileController {

	private static final MediaType MVT = MediaType.parseMediaType("application/vnd.mapbox-vector-tile");
	private final TileService service;

	@GetMapping("/api/v1/tiles/{layer}/{z}/{x}/{y}.mvt")
	public ResponseEntity<byte[]> tile(@PathVariable String layer, @PathVariable String z,
			@PathVariable String x, @PathVariable String y) {
		TileService.VectorTile tile = service.vectorTile(layer, z, x, y);
		CacheControl cache = tile.cacheable()
				? CacheControl.maxAge(Duration.ofHours(1)).cachePublic()
				: CacheControl.noStore();
		return ResponseEntity.ok().contentType(MVT).cacheControl(cache).body(tile.data());
	}
}
