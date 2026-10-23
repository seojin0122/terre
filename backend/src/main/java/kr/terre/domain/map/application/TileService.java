package kr.terre.domain.map.application;

import kr.terre.domain.map.model.TileCoords;
import kr.terre.domain.map.model.TileLayer;
import kr.terre.domain.map.model.TileRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 타일 요청을 검증하고 표시할 확대 단계의 타일만 조회한다. */
@Service
@RequiredArgsConstructor
public class TileService {

	private final TileRepository tiles;

	public record VectorTile(byte[] data, boolean cacheable) {
	}

	public VectorTile vectorTile(String layer, String z, String x, String y) {
		try {
			return vectorTile(layer, Integer.parseInt(z), Integer.parseInt(x), Integer.parseInt(y));
		} catch (NumberFormatException e) {
			throw new CustomException(ErrorCode.MAP_TILE_NOT_FOUND);
		}
	}

	public VectorTile vectorTile(String layer, int z, int x, int y) {
		TileLayer selected;
		TileCoords coords;
		try {
			selected = TileLayer.fromId(layer);
			coords = new TileCoords(z, x, y);
		} catch (IllegalArgumentException e) {
			throw new CustomException(ErrorCode.MAP_TILE_NOT_FOUND);
		}
		if (!selected.visibleAt(coords)) {
			return new VectorTile(new byte[0], selected.cacheable());
		}
		byte[] data = tiles.mvt(selected, coords);
		return new VectorTile(data == null ? new byte[0] : data, selected.cacheable());
	}
}
