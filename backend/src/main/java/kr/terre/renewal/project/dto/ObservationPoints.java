package kr.terre.renewal.project.dto;

import java.util.List;

/**
 * 고객 프로젝트 지도에 찍을 관측 지점(기능명세 27행 "지도 점 표시"). 컨설턴트 화면에서만 쓴다.
 *
 * @param withCoordinates 좌표 있는 기록 전체 수
 * @param points          지도에 찍는 점(보호등급 있는 기록 먼저, 최대 {@code limit}개)
 */
public record ObservationPoints(long withCoordinates, int limit, List<Point> points) {

    /** 점 하나: 위도 · 경도 · 종명 · 보호등급(I · II, 없으면 null) · 관측일 */
    public record Point(double lat, double lng, String speciesName, String grade, String observedOn) {
    }
}
