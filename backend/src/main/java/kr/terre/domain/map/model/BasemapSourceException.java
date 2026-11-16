package kr.terre.domain.map.model;

/** 배경 지도 제공처에서 타일을 받지 못했다(시간 초과 · 오류 응답 · 그림이 아닌 응답). */
public class BasemapSourceException extends RuntimeException {
	public BasemapSourceException(String message) { super(message); }
}
