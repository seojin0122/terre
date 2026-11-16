package kr.terre.domain.map.model;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.MediaType;

/** 일반지도(OpenStreetMap) 대신 고를 수 있는 배경 지도. 브이월드 WMTS 레이어 이름 · 그림 형식과 짝을 둔다. */
public enum BasemapLayer {
	/** 위성(항공) 영상 */
	SATELLITE("Satellite", "jpeg", MediaType.IMAGE_JPEG),
	/** 위성 영상 위에 겹치는 지명 · 도로 이름(투명 배경) */
	HYBRID("Hybrid", "png", MediaType.IMAGE_PNG);

	private final String wmtsName;
	private final String extension;
	private final MediaType mediaType;

	BasemapLayer(String wmtsName, String extension, MediaType mediaType) {
		this.wmtsName = wmtsName;
		this.extension = extension;
		this.mediaType = mediaType;
	}

	public String wmtsName() { return wmtsName; }
	public String extension() { return extension; }
	public MediaType mediaType() { return mediaType; }

	/** 주소의 레이어 이름(satellite · hybrid). 모르는 이름이면 비어 있다 */
	public static Optional<BasemapLayer> of(String name) {
		return Arrays.stream(values()).filter(l -> l.name().toLowerCase(Locale.ROOT).equals(name)).findFirst();
	}
}
