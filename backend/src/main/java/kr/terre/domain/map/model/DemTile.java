package kr.terre.domain.map.model;

/** Terrarium PNG 타일과 실제 고도 자료의 존재 여부. */
public record DemTile(byte[] data, boolean dataPresent) {

	public static final int MAX_ZOOM = 12;
	public static final int SIZE = 256;

	/** 원본 고도 자료 해상도까지만 제공하고 이후 확대는 지도에서 처리한다. */
	public static TileCoords coordinates(int z, int x, int y) {
		TileCoords coords = new TileCoords(z, x, y);
		if (z > MAX_ZOOM) {
			throw new IllegalArgumentException("없는 고도 타일 좌표입니다.");
		}
		return coords;
	}
}
