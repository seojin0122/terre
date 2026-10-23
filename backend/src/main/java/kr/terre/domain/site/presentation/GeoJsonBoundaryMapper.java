package kr.terre.domain.site.presentation;

import java.util.ArrayList;
import java.util.List;
import kr.terre.domain.site.model.Position;
import kr.terre.domain.site.model.SiteBoundary;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import tools.jackson.databind.JsonNode;

/**
 * 프론트가 보낸 GeoJSON 영역(Polygon · MultiPolygon)을 도메인 값 SiteBoundary 로 바꾼다.
 * GeoJSON 좌표는 [경도, 위도] 순서이고, 그대로 Position(lng, lat) 에 넣는다.
 *
 * <p>JsonNode(Jackson 이 읽은 JSON 나무 구조)로 받는 이유: Polygon 은 좌표가 3겹(고리 목록 → 점 목록 → [경도, 위도]),
 * MultiPolygon 은 4겹(폴리곤 목록 → 고리 목록 → 점 목록 → [경도, 위도])이라 깊이가 달라서
 * 하나의 고정된 자바 타입으로는 둘을 함께 받기 어렵다. 먼저 "type" 을 보고 깊이에 맞게 읽는다.
 */
// 객체를 만들 일이 없는 도구 클래스라서 생성자를 private 으로 막는다(Lombok 이 만들어 준다).
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class GeoJsonBoundaryMapper {

	/**
	 * GeoJSON geometry 하나를 SiteBoundary 로 바꾼다.
	 * geometry 가 없으면(자바 null 또는 JSON null) 영역 없음으로 보고 null 을 돌려준다.
	 */
	public static SiteBoundary toBoundary(JsonNode geometry) {
		// 1) 영역이 아예 없는 경우: 자바 null 이거나 JSON 의 null 이면 여기서 null 을 돌려주고 끝난다.
		if (geometry == null || geometry.isNull()) {
			return null;
		}
		// 2) "type" 칸의 글자를 꺼낸다. 예: "Polygon" 또는 "MultiPolygon". 칸이 없으면 빈 글자 "" 가 담긴다.
		String type = geometry.path("type").asString();
		// 3) "coordinates" 칸을 꺼낸다. 칸이 없으면 비어 있는 노드(MissingNode)가 담긴다.
		JsonNode coordinates = geometry.path("coordinates");
		// 4) Polygon 이면 coordinates 는 고리 목록이다 → 폴리곤 하나만 담은 영역을 만들어 돌려준다.
		if ("Polygon".equals(type)) {
			// 고리 목록을 폴리곤 하나로 바꾸고, 그 하나만 든 목록으로 SiteBoundary 를 만든다.
			return new SiteBoundary(List.of(toPolygon(coordinates)));
		}
		// 5) MultiPolygon 이면 coordinates 는 폴리곤 목록이다 → 폴리곤마다 바꿔서 순서대로 모은다.
		if ("MultiPolygon".equals(type)) {
			// 폴리곤 목록이 배열이 아니면(칸이 없거나 객체 · 숫자 등) 여기서 IllegalArgumentException 이 난다.
			requireArray(coordinates, "coordinates");
			// 바꾼 폴리곤을 모을 빈 목록. 반복이 끝나면 입력 폴리곤 수만큼 담긴다.
			List<List<List<Position>>> polygons = new ArrayList<>();
			// coordinates 안의 폴리곤(= 고리 목록)을 하나씩 꺼낸다.
			for (JsonNode polygon : coordinates) {
				// 꺼낸 폴리곤을 고리 목록으로 바꿔 목록 끝에 붙인다.
				polygons.add(toPolygon(polygon));
			}
			// 모은 폴리곤 목록으로 SiteBoundary 를 만들어 돌려준다.
			return new SiteBoundary(polygons);
		}
		// 6) 그 밖의 type(예: "Point", "")이면 영역으로 쓸 수 없으므로 예외를 던진다.
		//    (이 예외를 400 응답으로 바꾸는 일은 SiteRequest.toCommand 가 맡는다)
		throw new IllegalArgumentException("지원하지 않는 GeoJSON type 입니다: " + type);
	}

	/** 폴리곤 하나(고리 목록, 예: [[[경도,위도], ...]])를 고리 목록 List 로 바꾼다. */
	private static List<List<Position>> toPolygon(JsonNode rings) {
		// 0) 고리 목록이 배열이 아니면(예: coordinates 칸이 없음) 여기서 IllegalArgumentException 이 난다.
		requireArray(rings, "coordinates");
		// 1) 바꾼 고리를 모을 빈 목록. 첫 고리는 바깥 경계, 나머지는 구멍이다(순서를 그대로 지킨다).
		List<List<Position>> polygon = new ArrayList<>();
		// 2) 고리를 하나씩 꺼낸다.
		for (JsonNode ring : rings) {
			// 꺼낸 고리를 점 목록으로 바꿔 목록 끝에 붙인다.
			polygon.add(toRing(ring));
		}
		// 3) 고리 목록을 돌려준다.
		return polygon;
	}

	/** 고리 하나(점 목록, 예: [[126.978,37.566], ...])를 Position 목록으로 바꾼다. */
	private static List<Position> toRing(JsonNode points) {
		// 0) 점 목록이 배열이 아니면 여기서 IllegalArgumentException 이 난다.
		requireArray(points, "coordinates");
		// 1) 바꾼 점을 모을 빈 목록. 반복이 끝나면 입력 점 수만큼 담긴다.
		List<Position> ring = new ArrayList<>();
		// 2) 점을 하나씩 꺼낸다. point 는 [경도, 위도] 두 칸짜리 배열이다.
		for (JsonNode point : points) {
			// 점이 배열이 아니거나 칸이 2개 미만이거나 숫자가 아니면 여기서 IllegalArgumentException 이 난다.
			requireCoordinatePair(point);
			// 0번 칸이 경도, 1번 칸이 위도다. 예: [126.978, 37.566] → Position(lng=126.978, lat=37.566).
			ring.add(new Position(point.get(0).doubleValue(), point.get(1).doubleValue()));
		}
		// 3) 점 목록을 돌려준다.
		return ring;
	}

	// 노드가 배열이 아니면 거절한다. 칸이 없으면 MissingNode, 값이 null 이면 NullNode 라서 둘 다 배열이 아니다.
	private static void requireArray(JsonNode node, String name) {
		// 예: {"type":"Polygon"} 처럼 coordinates 가 없으면 isArray() 가 false 라서 걸린다.
		if (!node.isArray()) {
			throw new IllegalArgumentException("영역의 " + name + " 는 배열이어야 합니다.");
		}
	}

	// 점 하나가 [경도, 위도] 처럼 숫자 두 개 이상인 배열인지 확인한다.
	private static void requireCoordinatePair(JsonNode point) {
		// 1) 배열이 아니거나 칸이 2개 미만이면 거절한다. 예: [126.978] 또는 숫자 하나만 온 경우
		if (!point.isArray() || point.size() < 2) {
			throw new IllegalArgumentException("영역의 점은 [경도, 위도] 숫자 두 개여야 합니다.");
		}
		// 2) 경도(0번)와 위도(1번)가 숫자가 아니면 거절한다. 예: ["a", "b"] 또는 ["126.9", "37.5"] (글자는 숫자로 보지 않는다)
		if (!point.get(0).isNumber() || !point.get(1).isNumber()) {
			throw new IllegalArgumentException("영역의 점은 [경도, 위도] 숫자 두 개여야 합니다.");
		}
	}
}
