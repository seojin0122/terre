package kr.terre.domain.map.model;

/** 공개 지도에서 제공하는 레이어와 표시 확대 단계. */
public enum TileLayer {

	PROTECTED("protected", 0, false),
	SGG("sgg", 0, true),
	EMD("emd", 9, true);

	private final String id;
	private final int minZoom;
	private final boolean cacheable;

	TileLayer(String id, int minZoom, boolean cacheable) {
		this.id = id;
		this.minZoom = minZoom;
		this.cacheable = cacheable;
	}

	public static TileLayer fromId(String id) {
		for (TileLayer layer : values()) {
			if (layer.id.equals(id)) {
				return layer;
			}
		}
		throw new IllegalArgumentException("없는 타일 레이어입니다.");
	}

	public String id() {
		return id;
	}

	public boolean visibleAt(TileCoords coords) {
		return coords.z() >= minZoom;
	}

	public boolean cacheable() {
		return cacheable;
	}
}
