package kr.terre.domain.map.model;

/**
 * 배경 지도 타일을 그때그때 받아 오는 곳. 받은 그림은 서버에 보관하지 않는다(브이월드 오픈 API 자료는 실시간 표출만 하고 저장하지 않는다).
 */
public interface BasemapSource {

	/** 인증키가 설정되어 쓸 수 있는지 */
	boolean enabled();

	/** 타일 그림. 받지 못하면 {@link BasemapSourceException} */
	byte[] tile(BasemapLayer layer, TileCoords coords);
}
