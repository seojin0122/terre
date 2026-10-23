package kr.terre.domain.site.presentation;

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

	/** GeoJSON geometry 하나를 SiteBoundary 로 바꾼다. (구현은 GREEN 단계에서 채운다) */
	public static SiteBoundary toBoundary(JsonNode geometry) {
		// 아직 구현하지 않았다는 뜻으로 예외를 던진다. 테스트는 이 예외 때문에 실패한다.
		throw new UnsupportedOperationException();
	}
}
