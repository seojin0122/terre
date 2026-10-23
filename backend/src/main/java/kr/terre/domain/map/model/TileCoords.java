package kr.terre.domain.map.model;

/** 웹 메르카토르 타일 좌표와 확대 단계에 따른 경계 단순화 정도. */
public record TileCoords(int z, int x, int y) {

	private static final int MAX_ZOOM = 18;
	private static final double EARTH_CIRCUMFERENCE_M = 40075016.68557849;
	private static final int EXTENT = 4096;

	public TileCoords {
		if (z < 0 || z > MAX_ZOOM || x < 0 || y < 0 || x >= (1 << z) || y >= (1 << z)) {
			throw new IllegalArgumentException("없는 타일 좌표입니다.");
		}
	}

	/** 낮은 확대 단계에서는 두 칸보다 작은 굴곡을 줄여 타일 크기를 억제한다. */
	public double simplifyMeters() {
		return EARTH_CIRCUMFERENCE_M / (EXTENT * (1 << z)) * 2;
	}
}
