package kr.terre.domain.site.model;

import java.util.List;

/**
 * 사업장 영역. 하나 이상의 폴리곤으로 이루어진다.
 * 폴리곤 = 고리 목록(첫 고리가 바깥 경계, 나머지는 구멍), 고리 = 위치 목록(처음과 끝이 같아 닫혀 있다).
 * 만들 때 GeoJSON(RFC 7946) 규칙을 지키는지 검사하고, 어기면 IllegalArgumentException 을 던진다.
 *
 * <p>인자 예시: 삼각형 부지 두 곳을 가진 사업장. Position 의 인자 순서는 (경도, 위도)다.</p>
 * <pre>{@code
 * List<Position> ring1 = List.of(
 *         new Position(127.0, 37.0), // A
 *         new Position(127.1, 37.0), // B
 *         new Position(127.0, 37.1), // C
 *         new Position(127.0, 37.0)  // A: 첫 점을 반복해 고리를 닫는다.
 * );
 * List<Position> ring2 = List.of(
 *         new Position(128.0, 36.0), // D
 *         new Position(128.1, 36.0), // E
 *         new Position(128.0, 36.1), // F
 *         new Position(128.0, 36.0)  // D: 첫 점을 반복해 고리를 닫는다.
 * );
 * List<List<Position>> polygon1 = List.of(ring1);
 * List<List<Position>> polygon2 = List.of(ring2);
 * List<List<List<Position>>> polygons = List.of(polygon1, polygon2);
 * SiteBoundary boundary = new SiteBoundary(polygons);
 * }</pre>
 *
 * <p>위 예시의 중첩 구조는 polygons = [[[A, B, C, A]], [[D, E, F, D]]] 다.
 * 가장 바깥 목록은 폴리곤 목록, 그 안은 고리 목록, 가장 안은 점 목록이다.
 * 아래 검사는 인자를 수정하지 않는다. 반복문은 polygon 과 ring 이 참조하는 원소를 순서대로 바꾼다.</p>
 */
public record SiteBoundary(List<List<List<Position>>> polygons) {

	/** 고리 하나가 닫히려면 필요한 최소 점 개수. 삼각형(3점) + 닫는 점(첫 점 반복) 1개 = 4점이다. */
	private static final int MIN_RING_POINTS = 4;

	/** record 의 컴팩트 생성자: 인자를 검사하고, 정상 종료되면 record 가 그 인자를 필드에 자동으로 저장한다. */
	public SiteBoundary {
		// 1) polygons = [polygon1, polygon2]. null 도 빈 목록도 아니므로 통과하고, 목록은 그대로다.
		requirePolygons(polygons);
		// 2) 바깥 반복문은 두 번 실행된다. 첫 회 polygon = [ring1], 다음 회 polygon = [ring2] 다.
		//    polygons 자체는 그대로이고, polygon 이 현재 검사할 폴리곤을 참조한다.
		for (List<List<Position>> polygon : polygons) {
			// 2-1) 첫 회에는 [ring1], 다음 회에는 [ring2] 를 넘긴다. 각각 고리가 한 개 있으므로 통과한다.
			requireRings(polygon);
			// 2-2) 각 폴리곤의 고리를 순서대로 참조한다. 예시에서는 폴리곤마다 고리가 하나씩이다.
			//      첫 폴리곤의 ring = [A, B, C, A], 둘째 폴리곤의 ring = [D, E, F, D] 다.
			for (List<Position> ring : polygon) {
				// 2-3) 현재 ring 의 점 개수를 검사한다. 두 고리 모두 size() = 4 라서 최소 개수를 만족한다.
				requireEnoughPoints(ring);
				// 2-4) 첫 고리는 A 와 A, 둘째 고리는 D 와 D 를 비교한다. 좌표가 같아 모두 통과한다.
				requireClosed(ring);
				// 2-5) 현재 고리의 점을 하나씩 검사한다. 예시의 모든 경도와 위도가 허용 범위 안이라 통과한다.
				//      이 검사들 전후로 ring 의 점 순서와 좌표값은 바뀌지 않는다.
				requireValidCoordinates(ring);
			}
		}
		// 3) 정상 종료 후 this.polygons 에 전달받은 polygons 참조가 자동으로 저장된다.
		//    검사 중 예외가 발생하면 생성자가 끝까지 완료되지 않아 새 SiteBoundary 를 받을 수 없다.
	}

	/** 규칙 1: 폴리곤 목록이 null 이거나 비어 있으면 거절한다. 영역이라면 폴리곤이 최소 1개는 있어야 한다. */
	private static void requirePolygons(List<List<List<Position>>> polygons) {
		// polygons = [polygon1, polygon2] 이면 null 검사와 isEmpty() 가 모두 false 다.
		// null 이면 || 의 뒤쪽을 평가하지 않으므로 isEmpty() 를 호출하지 않고 예외로 넘어간다.
		if (polygons == null || polygons.isEmpty()) {
			// 폴리곤 목록이 없으므로 이후의 반복문을 실행하지 않고 객체 생성을 중단한다.
			throw new IllegalArgumentException("영역에는 폴리곤이 1개 이상 있어야 합니다.");
		}
	}

	/** 규칙 2: 폴리곤 하나에는 고리(바깥 경계)가 최소 1개 있어야 한다. */
	private static void requireRings(List<List<Position>> polygon) {
		// polygon = [ring1] 이면 null 검사와 isEmpty() 가 모두 false 다. [ring2] 도 같은 방식으로 통과한다.
		if (polygon == null || polygon.isEmpty()) {
			// 고리가 하나도 없는 폴리곤은 모양을 알 수 없으므로 객체 생성을 중단한다.
			throw new IllegalArgumentException("폴리곤에는 고리가 1개 이상 있어야 합니다.");
		}
	}

	/** 규칙 3: 고리 하나에는 점이 4개 이상 있어야 한다. */
	private static void requireEnoughPoints(List<Position> ring) {
		// ring = [A, B, C, A] 이면 size() = 4, 4 < 4 는 false 라서 통과한다.
		// [A, B, C] 처럼 점이 세 개면 3 < 4 가 true 라서 예외가 발생한다.
		if (ring == null || ring.size() < MIN_RING_POINTS) {
			// null 고리나 점 개수가 부족한 고리는 검사에 실패했으므로 객체 생성을 중단한다.
			throw new IllegalArgumentException("고리에는 점이 " + MIN_RING_POINTS + "개 이상 있어야 합니다.");
		}
	}

	/** 규칙 4: 고리의 첫 점과 마지막 점이 같아야 한다(닫힌 고리). */
	private static void requireClosed(List<Position> ring) {
		// 1) ring = [A, B, C, A] 에서 인덱스 0 의 점을 참조한다. first = Position(127.0, 37.0) 이다.
		Position first = ring.get(0);
		// 2) size() - 1 = 3 이므로 인덱스 3 의 점을 참조한다. last = Position(127.0, 37.0) 이다.
		Position last = ring.get(ring.size() - 1);
		// 3) Position 은 record 라서 경도와 위도 값을 비교한다. 예시에서는 equals() 가 true, !true 는 false 다.
		//    둘째 고리도 first = D, last = D 이므로 통과한다. ring 에서 점을 꺼내 지우는 동작은 없다.
		if (!first.equals(last)) {
			// 좌표가 다르면 고리가 닫히지 않았으므로 객체 생성을 중단한다.
			throw new IllegalArgumentException("고리의 첫 점과 마지막 점이 같아야 합니다(닫힌 고리).");
		}
	}

	/** 규칙 5: 모든 점의 경도는 -180~180, 위도는 -90~90 이어야 한다(경계값 포함). */
	private static void requireValidCoordinates(List<Position> ring) {
		// ring = [A, B, C, A] 이면 point 는 A → B → C → A 순서로 각 점을 참조한다.
		// 둘째 고리에서는 D → E → F → D 순서다. 매 회 좌표를 읽기만 한다.
		for (Position point : ring) {
			// 1) point = A 이면 lng() = 127.0. 127.0 >= -180 && 127.0 <= 180 은 true 다.
			boolean validLng = point.lng() >= -180 && point.lng() <= 180;
			// 2) point = A 이면 lat() = 37.0. 37.0 >= -90 && 37.0 <= 90 은 true 다.
			boolean validLat = point.lat() >= -90 && point.lat() <= 90;
			// 3) 예시에서는 !true || !true = false 라서 통과한다. B, C 와 둘째 고리의 점도 모두 통과한다.
			//    범위 밖 값이나 NaN(숫자가 아닌 값)이면 해당 비교가 false 가 되어 예외로 넘어간다.
			if (!validLng || !validLat) {
				// 좌표가 허용 범위를 벗어났으므로 보정하지 않고 객체 생성을 중단한다.
				throw new IllegalArgumentException("경도는 -180~180, 위도는 -90~90 범위 안이어야 합니다.");
			}
		}
	}
}
