package kr.terre.domain.site.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import kr.terre.domain.site.model.Position;
import kr.terre.domain.site.model.SiteBoundary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class GeoJsonBoundaryMapperTest {

	// JSON 글자를 JsonNode(나무 구조)로 읽어 주는 Jackson 도구. Spring 없이 직접 만든다.
	private final ObjectMapper objectMapper = new ObjectMapper();

	@Test
	void Polygon_을_받으면_폴리곤_하나짜리_영역으로_바꾸고_좌표는_경도_위도_순서로_넣는다() {
		// 준비(Given): 프론트가 보내는 모양의 GeoJSON Polygon. 고리 1개, 점 5개(처음과 끝이 같아 닫힘), 좌표는 [경도, 위도].
		String json = """
				{"type":"Polygon","coordinates":[[[126.978,37.566],[126.980,37.566],[126.980,37.5675],[126.978,37.5675],[126.978,37.566]]]}
				""";
		// 준비(Given): 글자를 JsonNode 로 읽는다. geometry 에는 "type" 과 "coordinates" 두 칸이 담긴다.
		JsonNode geometry = objectMapper.readTree(json);

		// 실행(When): GeoJSON 을 도메인 값 SiteBoundary 로 바꾼다.
		SiteBoundary boundary = GeoJsonBoundaryMapper.toBoundary(geometry);

		// 검증(Then): Polygon 은 폴리곤 하나이므로 polygons 크기는 1 이어야 한다.
		assertThat(boundary.polygons()).hasSize(1);
		// 검증(Then): 첫 폴리곤의 고리 목록을 꺼낸다(구멍이 없으니 바깥 경계 하나뿐).
		List<List<Position>> rings = boundary.polygons().get(0);
		// 검증(Then): 입력에 고리가 1개였으므로 1 이어야 한다.
		assertThat(rings).hasSize(1);
		// 검증(Then): 입력 고리의 점이 5개였으므로 하나도 빠지지 않고 5개여야 한다.
		assertThat(rings.get(0)).hasSize(5);
		// 검증(Then): [126.978, 37.566] 은 [경도, 위도] 이므로 Position(lng=126.978, lat=37.566) 이어야 한다(순서가 뒤집히면 안 된다).
		assertThat(rings.get(0).get(0)).isEqualTo(new Position(126.978, 37.566));
	}

	@Test
	void MultiPolygon_을_받으면_구역마다_폴리곤_하나씩_순서대로_넣는다() {
		// 준비(Given): 떨어진 두 구역. 첫째는 서울 시청 근처 사각형, 둘째는 같은 크기를 경도 +0.1 옮긴 사각형. 좌표는 [경도, 위도].
		String json = """
				{"type":"MultiPolygon","coordinates":[
				  [[[126.978,37.566],[126.980,37.566],[126.980,37.5675],[126.978,37.5675],[126.978,37.566]]],
				  [[[127.078,37.566],[127.080,37.566],[127.080,37.5675],[127.078,37.5675],[127.078,37.566]]]
				]}
				""";
		// 준비(Given): 글자를 JsonNode 로 읽는다. coordinates 에는 폴리곤 2개가 담긴다.
		JsonNode geometry = objectMapper.readTree(json);

		// 실행(When): GeoJSON 을 도메인 값 SiteBoundary 로 바꾼다.
		SiteBoundary boundary = GeoJsonBoundaryMapper.toBoundary(geometry);

		// 검증(Then): 입력에 구역이 2개였으므로 polygons 크기도 2 여야 한다.
		assertThat(boundary.polygons()).hasSize(2);
		// 검증(Then): 순서가 지켜졌다면 두 번째 폴리곤의 바깥 고리 첫 점은 둘째 구역의 첫 점 Position(127.078, 37.566) 이어야 한다.
		assertThat(boundary.polygons().get(1).get(0).get(0)).isEqualTo(new Position(127.078, 37.566));
	}

	// 아래 3개(toGeoJson)도 RED 없이 처음부터 통과하는 테스트다. 영역을 GeoJSON 으로 되돌릴 때 좌표 순서나 구역 순서가 틀리면
	// 지도에서 위치가 어긋나므로 확인한다.

	@Test
	void Polygon_을_영역으로_바꿨다가_다시_GeoJSON_으로_바꾸면_처음_JSON_과_같다() {
		// 준비(Given): 사각형 Polygon. 고리 1개, 점 5개(처음과 끝이 같아 닫힘), 좌표는 [경도, 위도].
		String json = """
				{"type":"Polygon","coordinates":[[[126.978,37.566],[126.980,37.566],[126.980,37.5675],[126.978,37.5675],[126.978,37.566]]]}
				""";
		// 준비(Given): 글자를 JsonNode 로 읽는다. 비교할 "처음 JSON" 이 된다.
		JsonNode original = objectMapper.readTree(json);
		// 준비(Given): GeoJSON 을 도메인 값 SiteBoundary 로 바꾼다.
		SiteBoundary boundary = GeoJsonBoundaryMapper.toBoundary(original);

		// 실행(When): 도메인 값을 다시 GeoJSON 으로 바꾼다.
		JsonNode result = GeoJsonBoundaryMapper.toGeoJson(boundary);

		// 검증(Then): 왕복해도 type · 좌표 순서 · 점 개수가 그대로여야 하므로 처음 JSON 과 같아야 한다.
		assertThat(result).isEqualTo(original);
	}

	@Test
	void 구역이_둘이면_MultiPolygon_으로_내보내고_순서를_지킨다() {
		// 준비(Given): 서로 다른 두 사각형 구역을 가진 영역. 첫째는 경도 126.978, 둘째는 경도 127.078 에서 시작한다.
		SiteBoundary boundary = new SiteBoundary(List.of(
				List.of(List.of(new Position(126.978, 37.566), new Position(126.980, 37.566),
						new Position(126.980, 37.5675), new Position(126.978, 37.5675), new Position(126.978, 37.566))),
				List.of(List.of(new Position(127.078, 37.566), new Position(127.080, 37.566),
						new Position(127.080, 37.5675), new Position(127.078, 37.5675), new Position(127.078, 37.566)))));

		// 실행(When): 영역을 GeoJSON 으로 바꾼다.
		JsonNode result = GeoJsonBoundaryMapper.toGeoJson(boundary);

		// 검증(Then): 구역이 2개이므로 Polygon 이 아니라 MultiPolygon 이어야 한다.
		assertThat(result.path("type").asString()).isEqualTo("MultiPolygon");
		// 검증(Then): 폴리곤 목록의 크기가 구역 수와 같은 2 여야 한다.
		assertThat(result.path("coordinates")).hasSize(2);
		// 검증(Then): 두 번째 폴리곤의 바깥 고리 첫 점은 [경도, 위도] 순서로 [127.078, 37.566] 이어야 한다(순서가 바뀌거나 뒤집히면 안 된다).
		assertThat(result.path("coordinates").get(1).get(0).get(0))
				.isEqualTo(objectMapper.readTree("[127.078,37.566]"));
	}

	@Test
	void 영역이_없으면_null_을_돌려준다() {
		// 실행(When): 영역이 없는(null) 사업장을 GeoJSON 으로 바꾼다.
		JsonNode result = GeoJsonBoundaryMapper.toGeoJson(null);

		// 검증(Then): 내보낼 영역이 없으므로 결과도 null 이어야 한다(응답의 boundary 칸이 null 로 내려간다).
		assertThat(result).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"type\":{}}", "{\"type\":[]}"})
	void type이_객체나_배열이면_IllegalArgumentException으로_거절한다(String json) {
		JsonNode geometry = objectMapper.readTree(json);

		assertThatThrownBy(() -> GeoJsonBoundaryMapper.toBoundary(geometry))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// 아래 3개는 RED 없이 통과하는 보강 테스트다. 모양이 틀린 입력이 NullPointerException 이 아니라
	// 쉬운 메시지의 IllegalArgumentException 이 되는지 확인한다(컨트롤러가 이를 400 으로 바꾼다).

	@Test
	void coordinates_칸이_없으면_IllegalArgumentException_으로_거절한다() {
		// 준비(Given): type 만 있고 coordinates 칸이 없는 Polygon.
		JsonNode geometry = objectMapper.readTree("""
				{"type":"Polygon"}
				""");

		// 실행(When) + 검증(Then): 칸이 없으면 NullPointerException 이 아니라 IllegalArgumentException 이어야 한다.
		assertThatThrownBy(() -> GeoJsonBoundaryMapper.toBoundary(geometry))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 점에_숫자가_하나뿐이면_IllegalArgumentException_으로_거절한다() {
		// 준비(Given): 점 하나가 [경도] 한 칸뿐인 Polygon. 위도 칸이 없다.
		JsonNode geometry = objectMapper.readTree("""
				{"type":"Polygon","coordinates":[[[126.978],[126.980,37.566],[126.980,37.5675],[126.978,37.566]]]}
				""");

		// 실행(When) + 검증(Then): 두 번째 칸을 읽다가 NullPointerException 이 나지 않고 IllegalArgumentException 이어야 한다.
		assertThatThrownBy(() -> GeoJsonBoundaryMapper.toBoundary(geometry))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 점의_값이_숫자가_아니면_IllegalArgumentException_으로_거절한다() {
		// 준비(Given): 첫 점이 글자 ["a","b"] 인 Polygon. 글자는 숫자로 보지 않는다.
		JsonNode geometry = objectMapper.readTree("""
				{"type":"Polygon","coordinates":[[["a","b"],[126.980,37.566],[126.980,37.5675],[126.978,37.566]]]}
				""");

		// 실행(When) + 검증(Then): 글자가 조용히 0.0 이 되지 않고 IllegalArgumentException 이어야 한다.
		assertThatThrownBy(() -> GeoJsonBoundaryMapper.toBoundary(geometry))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
