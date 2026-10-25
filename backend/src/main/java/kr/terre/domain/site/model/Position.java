package kr.terre.domain.site.model;

/** 지도 위의 한 점. 좌표 순서는 (경도, 위도) 이다. */
public record Position(double lng, double lat) {
}
