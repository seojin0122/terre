package kr.terre.domain.map.model;

/** 검증된 레이어와 좌표에 해당하는 벡터 타일 조회 포트. */
public interface TileRepository {

	byte[] mvt(TileLayer layer, TileCoords coords);
}
