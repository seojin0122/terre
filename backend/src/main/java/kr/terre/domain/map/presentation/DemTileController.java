package kr.terre.domain.map.presentation;

import kr.terre.domain.map.application.DemTileService;
import kr.terre.domain.map.model.DemTile;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.DigestUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 지형 렌더링에 필요한 고도 PNG를 자료 존재 여부와 함께 제공한다. */
@RestController
@RequiredArgsConstructor
public class DemTileController {

	private final DemTileService service;

	@GetMapping("/api/v1/tiles/dem/{z}/{x}/{y}.png")
	public ResponseEntity<byte[]> tile(@PathVariable String z, @PathVariable String x, @PathVariable String y) {
		DemTile tile = service.tile(z, x, y);
		CacheControl cache = tile.dataPresent()
				? CacheControl.noCache().cachePublic()
				: CacheControl.noStore();
		return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(cache)
				.eTag(tile.dataPresent() ? DigestUtils.md5DigestAsHex(tile.data()) : null)
				.header("X-Terre-DEM", tile.dataPresent() ? "data" : "missing").body(tile.data());
	}
}
