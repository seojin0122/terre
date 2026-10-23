package kr.terre.domain.site.presentation;

import java.util.ArrayList;
import java.util.List;
import kr.terre.domain.site.model.Position;
import kr.terre.domain.site.model.SiteBoundary;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * 프론트가 보낸 GeoJSON 영역(Polygon · MultiPolygon)을 도메인 값 SiteBoundary 로 바꾸고(toBoundary),
 * 반대로 SiteBoundary 를 응답용 GeoJSON 으로 되돌린다(toGeoJson).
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
		// 2) 문자열인지 먼저 확인해 잘못된 자료형도 기존 입력 오류 경로로 거절한다.
		JsonNode typeNode = geometry.path("type");
		if (!typeNode.isString()) {
			throw new IllegalArgumentException("영역의 type 은 문자열이어야 합니다.");
		}
		String type = typeNode.asString();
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

	/**
	 * 도메인 값 SiteBoundary 를 GeoJSON geometry 로 되돌린다(toBoundary 의 반대 방향).
	 * 영역이 없으면(null) null 을 돌려준다. 폴리곤이 1개면 Polygon, 2개 이상이면 MultiPolygon 이다.
	 * 점은 [경도, 위도] 순서로 내보낸다. 예: Position(lng=126.978, lat=37.566) → [126.978, 37.566].
	 */
	public static ObjectNode toGeoJson(SiteBoundary boundary) {
		// 1) 영역이 없으면 내보낼 geometry 도 없으므로 null 을 돌려주고 끝난다.
		if (boundary == null) {
			return null;
		}
		// 2) JSON 객체를 만들어 주는 공장. 비어 있는 객체 {} 를 새로 만들 때 쓴다.
		JsonNodeFactory factory = JsonNodeFactory.instance;
		// 3) 결과가 될 빈 JSON 객체 {} 를 만든다. 아래에서 "type" 과 "coordinates" 를 채운다.
		ObjectNode geometry = factory.objectNode();
		// 4) 폴리곤이 1개뿐이면 Polygon 이다. coordinates 는 고리 목록(3겹)이다.
		if (boundary.polygons().size() == 1) {
			// "type" 칸에 "Polygon" 을 넣는다.
			geometry.put("type", "Polygon");
			// 첫 폴리곤을 고리 목록 JSON 으로 바꿔 "coordinates" 칸에 넣는다.
			geometry.set("coordinates", toRingsNode(boundary.polygons().get(0)));
			// 만든 객체를 돌려준다. 예: {"type":"Polygon","coordinates":[[[126.978,37.566], ...]]}
			return geometry;
		}
		// 5) 폴리곤이 2개 이상이면 MultiPolygon 이다. coordinates 는 폴리곤 목록(4겹)이다.
		geometry.put("type", "MultiPolygon");
		// 폴리곤을 담을 빈 JSON 배열 [] 을 만든다.
		ArrayNode polygons = factory.arrayNode();
		// 폴리곤을 순서대로 하나씩 꺼낸다(순서를 그대로 지킨다).
		for (List<List<Position>> polygon : boundary.polygons()) {
			// 꺼낸 폴리곤을 고리 목록 JSON 으로 바꿔 배열 끝에 붙인다.
			polygons.add(toRingsNode(polygon));
		}
		// 폴리곤 배열을 "coordinates" 칸에 넣는다.
		geometry.set("coordinates", polygons);
		// 만든 객체를 돌려준다.
		return geometry;
	}

	/** 폴리곤 하나(고리 목록)를 JSON 배열 [[[경도,위도], ...], ...] 로 바꾼다. */
	private static ArrayNode toRingsNode(List<List<Position>> rings) {
		// 1) 고리를 담을 빈 JSON 배열 [] 을 만든다.
		ArrayNode ringsNode = JsonNodeFactory.instance.arrayNode();
		// 2) 고리를 순서대로 하나씩 꺼낸다(첫 고리가 바깥 경계, 나머지는 구멍 — 순서를 그대로 지킨다).
		for (List<Position> ring : rings) {
			// 3) 이 고리의 점을 담을 빈 JSON 배열 [] 을 만든다.
			ArrayNode pointsNode = JsonNodeFactory.instance.arrayNode();
			// 4) 점을 하나씩 꺼낸다.
			for (Position point : ring) {
				// 5) 경도 먼저, 위도 나중에 담은 두 칸짜리 배열을 만든다. 예: Position(126.978, 37.566) → [126.978, 37.566]
				pointsNode.add(JsonNodeFactory.instance.arrayNode().add(point.lng()).add(point.lat()));
			}
			// 6) 점 배열을 고리 배열 끝에 붙인다.
			ringsNode.add(pointsNode);
		}
		// 7) 만든 고리 배열을 돌려준다.
		return ringsNode;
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
