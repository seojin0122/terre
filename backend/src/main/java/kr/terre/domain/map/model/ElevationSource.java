package kr.terre.domain.map.model;

/** 고도 타일을 읽고 자료가 없는 칸은 평평한 타일로 채우는 포트. */
public interface ElevationSource {

	DemTile tile(TileCoords coords);
}
