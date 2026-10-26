package kr.terre.domain.map.model;

/** 자료 누락과 구별해야 하는 고도 타일 저장소의 읽기 실패. */
public class ElevationSourceException extends RuntimeException {

	public ElevationSourceException(Throwable cause) {
		super("고도 타일을 읽지 못했습니다.", cause);
	}
}
