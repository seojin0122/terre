package kr.terre.domain.map.application;

import kr.terre.domain.map.model.DemTile;
import kr.terre.domain.map.model.ElevationSource;
import kr.terre.domain.map.model.ElevationSourceException;
import kr.terre.domain.map.model.TileCoords;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 고도 타일 좌표를 확인하고 저장소 오류를 공통 오류로 바꾼다. */
@Service
@RequiredArgsConstructor
public class DemTileService {

	private final ElevationSource elevations;

	public DemTile tile(String z, String x, String y) {
		TileCoords coords;
		try {
			coords = DemTile.coordinates(Integer.parseInt(z), Integer.parseInt(x), Integer.parseInt(y));
		} catch (IllegalArgumentException e) {
			throw new CustomException(ErrorCode.MAP_TILE_NOT_FOUND);
		}
		try {
			return elevations.tile(coords);
		} catch (ElevationSourceException e) {
			throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}
}
