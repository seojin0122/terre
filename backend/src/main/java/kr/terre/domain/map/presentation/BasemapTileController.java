package kr.terre.domain.map.presentation;

import java.time.Duration;
import kr.terre.domain.map.model.BasemapLayer;
import kr.terre.domain.map.model.BasemapSource;
import kr.terre.domain.map.model.BasemapSourceException;
import kr.terre.domain.map.model.TileCoords;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 지도 화면의 '위성지도' 배경. 로그인한 사용자만 쓴다(공개하면 우리 인증키로 누구나 받아 가는 중계가 된다).
 * 인증키가 없으면 404, 제공처가 응답하지 않으면 503 이고, 화면은 일반지도로 돌아간다.
 */
@RestController
@RequiredArgsConstructor
public class BasemapTileController {

	private final BasemapSource source;

	@GetMapping("/api/v1/tiles/basemap/{layer}/{z}/{x}/{y}")
	public ResponseEntity<byte[]> tile(@PathVariable String layer, @PathVariable String z, @PathVariable String x,
			@PathVariable String y) {
		BasemapLayer basemap = BasemapLayer.of(layer).orElseThrow(() -> new CustomException(ErrorCode.MAP_TILE_NOT_FOUND));
		TileCoords coords;
		try {
			coords = new TileCoords(Integer.parseInt(z), Integer.parseInt(x), Integer.parseInt(y));
		} catch (IllegalArgumentException e) {
			throw new CustomException(ErrorCode.MAP_TILE_NOT_FOUND);
		}
		if (!source.enabled()) throw new CustomException(ErrorCode.MAP_TILE_NOT_FOUND);
		byte[] image;
		try {
			image = source.tile(basemap, coords);
		} catch (BasemapSourceException e) {
			throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
		}
		// 서버에는 두지 않고, 같은 사용자의 브라우저만 하루 동안 다시 쓴다
		return ResponseEntity.ok().contentType(basemap.mediaType())
				.cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate()).body(image);
	}
}
