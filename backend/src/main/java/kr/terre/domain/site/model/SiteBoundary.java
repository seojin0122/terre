package kr.terre.domain.site.model;

import java.util.List;

/**
 * 사업장 영역. 하나 이상의 폴리곤으로 이루어진다.
 * 폴리곤 = 고리 목록(첫 고리가 바깥 경계, 나머지는 구멍), 고리 = 위치 목록(처음과 끝이 같아 닫혀 있다).
 * 만들 때 GeoJSON(RFC 7946) 규칙을 지키는지 검사하고, 어기면 IllegalArgumentException 을 던진다.
 */
public record SiteBoundary(List<List<List<Position>>> polygons) {

	/** 고리 하나가 닫히려면 필요한 최소 점 개수. 삼각형(3점) + 닫는 점(첫 점 반복) 1개 = 4점이다. */
	private static final int MIN_RING_POINTS = 4;

	/** record 의 "컴팩트 생성자": 객체가 만들어지기 직전에 한 번 실행되어 값을 검사한다. */
	public SiteBoundary {
		// 1) 폴리곤 목록 자체를 검사한다. 비어 있으면 여기서 예외가 나고 아래로 내려가지 않는다.
		requirePolygons(polygons);
		// 2) 폴리곤을 하나씩 꺼내 고리 → 점 순서로 안쪽 규칙을 검사한다.
		for (List<List<Position>> polygon : polygons) {
			// 2-1) 이 폴리곤에 고리가 1개 이상 있는지 검사한다.
			requireRings(polygon);
			// 2-2) 고리를 하나씩 꺼내 점 개수 · 닫힘 · 좌표 범위를 검사한다.
			for (List<Position> ring : polygon) {
				// 점이 4개 미만이면 면을 이룰 수 없으므로 예외가 난다.
				requireEnoughPoints(ring);
				// 첫 점과 마지막 점이 다르면 고리가 닫히지 않은 것이므로 예외가 난다.
				requireClosed(ring);
				// 경도 -180~180, 위도 -90~90 을 벗어나는 점이 있으면 예외가 난다.
				requireValidCoordinates(ring);
			}
		}
	}

	/** 규칙 1: 폴리곤 목록이 null 이거나 비어 있으면 거절한다. 영역이라면 폴리곤이 최소 1개는 있어야 한다. */
	private static void requirePolygons(List<List<List<Position>>> polygons) {
		// polygons 가 null 이거나 빈 목록이면 "영역이 없다"는 뜻이므로 거절한다.
		if (polygons == null || polygons.isEmpty()) {
			throw new IllegalArgumentException("영역에는 폴리곤이 1개 이상 있어야 합니다.");
		}
	}

	/** 규칙 2: 폴리곤 하나에는 고리(바깥 경계)가 최소 1개 있어야 한다. */
	private static void requireRings(List<List<Position>> polygon) {
		// 고리가 하나도 없는 폴리곤은 모양을 알 수 없으므로 거절한다.
		if (polygon == null || polygon.isEmpty()) {
			throw new IllegalArgumentException("폴리곤에는 고리가 1개 이상 있어야 합니다.");
		}
	}

	/** 규칙 3: 고리 하나에는 점이 4개 이상 있어야 한다. */
	private static void requireEnoughPoints(List<Position> ring) {
		// 예: 점이 3개뿐이면 (삼각형 + 닫는 점)이 되지 못하므로 거절한다.
		if (ring == null || ring.size() < MIN_RING_POINTS) {
			throw new IllegalArgumentException("고리에는 점이 " + MIN_RING_POINTS + "개 이상 있어야 합니다.");
		}
	}

	/** 규칙 4: 고리의 첫 점과 마지막 점이 같아야 한다(닫힌 고리). */
	private static void requireClosed(List<Position> ring) {
		// 1) 고리의 첫 점을 꺼낸다.
		Position first = ring.get(0);
		// 2) 고리의 마지막 점을 꺼낸다.
		Position last = ring.get(ring.size() - 1);
		// 3) 두 점의 경도·위도가 하나라도 다르면 선이 끊긴 것이므로 거절한다.
		if (!first.equals(last)) {
			throw new IllegalArgumentException("고리의 첫 점과 마지막 점이 같아야 합니다(닫힌 고리).");
		}
	}

	/** 규칙 5: 모든 점의 경도는 -180~180, 위도는 -90~90 이어야 한다(경계값 포함). */
	private static void requireValidCoordinates(List<Position> ring) {
		// 고리의 점을 하나씩 확인한다.
		for (Position point : ring) {
			// 범위 안일 때 true 가 되는 식을 부정(!)한다. NaN(숫자가 아닌 값)은 비교가 모두 false 라서 여기서 걸린다.
			boolean validLng = point.lng() >= -180 && point.lng() <= 180;
			boolean validLat = point.lat() >= -90 && point.lat() <= 90;
			// 경도나 위도 중 하나라도 범위를 벗어나면 거절한다.
			if (!validLng || !validLat) {
				throw new IllegalArgumentException("경도는 -180~180, 위도는 -90~90 범위 안이어야 합니다.");
			}
		}
	}
}
