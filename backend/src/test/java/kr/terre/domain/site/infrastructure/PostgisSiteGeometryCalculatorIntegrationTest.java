package kr.terre.domain.site.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import kr.terre.domain.site.model.GeometryMetrics;
import kr.terre.domain.site.model.Position;
import kr.terre.domain.site.model.SiteBoundary;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Polygon;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 폴리곤만 넣으면 면적(ha)과 대표점이 PostGIS 로 계산되는지 실제 DB 로 확인한다.
 * 계산만 하고 행을 만들지 않으므로 정리할 것이 없다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class PostgisSiteGeometryCalculatorIntegrationTest {

	@Autowired
	SiteGeometryCalculator calculator;

	// 닫힌 고리(처음 점 = 끝 점)를 (경도, 위도) 쌍으로 쉽게 만드는 도우미
	//  - 그림으로 보기: https://en.wikipedia.org/wiki/Well-known_text_representation_of_geometry
	//    ("Geometry primitives (2D)" 표의 Polygon 그림. 예: POLYGON ((30 10, 40 40, 20 40, 10 20, 30 10)) 은 처음 점 30 10 으로 돌아와 닫힌다)
	//  - 규칙 원문(GeoJSON, RFC 7946): https://datatracker.ietf.org/doc/html/rfc7946#section-3.1.6
	//    고리는 4개 이상의 점이고 처음과 끝 점의 값이 같아야 한다(3.1.6). 점은 [경도, 위도] 순서다(3.1.1)
	private static List<Position> ring(double... lngLat) {
		// 결과를 담을 목록
		List<Position> points = new ArrayList<>();
		// 두 개씩 끊어 (경도, 위도) 위치로 바꿔 담는다
		for (int i = 0; i < lngLat.length; i += 2) {
			points.add(new Position(lngLat[i], lngLat[i + 1]));
		}
		// 완성된 고리를 돌려준다
		return points;
	}

	// 서울 시청 근처 직사각형 (경도 126.9780~126.9800, 위도 37.5660~37.5675)
	private static List<List<Position>> cityHallRectangle() {
		return List.of(ring(126.9780, 37.5660, 126.9800, 37.5660, 126.9800, 37.5675,
				126.9780, 37.5675, 126.9780, 37.5660));
	}

	@Test
	void 직사각형_폴리곤의_면적과_대표점이_계산된다() {
		// 준비(Given): 폴리곤 하나짜리 영역
		SiteBoundary boundary = new SiteBoundary(List.of(cityHallRectangle()));

		// 실행(When): 면적과 대표점을 계산한다
		GeometryMetrics metrics = calculator.measure(boundary).orElseThrow();

		// 검증(Then): 위도 37.57 에서 경도 1° ≈ 88.4km, 위도 1° ≈ 111.2km 이므로
		// 약 176.8m x 166.8m ≈ 2.95ha. 근사 오차를 감안해 2.95 ± 0.03 안이어야 한다
		assertThat(metrics.areaHa()).isBetween(new BigDecimal("2.92"), new BigDecimal("2.98"));
		// 검증(Then): 대표점의 경도가 직사각형 경도 범위 안이어야 한다
		assertThat(metrics.lng()).isBetween(126.9780, 126.9800);
		// 검증(Then): 대표점의 위도가 직사각형 위도 범위 안이어야 한다
		assertThat(metrics.lat()).isBetween(37.5660, 37.5675);
	}

	@Test
	void 오목한_ㄴ자_폴리곤에서도_대표점이_폴리곤_안에_있다() {
		// 준비(Given): 가는 ㄴ자 모양. 무게중심(●)은 두 팔 사이의 빈 구석(영역 밖)에 놓이고, 대표점(★)은 영역 안에 놓인다.
		//   (개략도. 비율은 맞지 않고, 좌표는 PostGIS 로 계산한 값이다)
		//
		//   위도
		//   37.570  ┌─┐
		//           │ │
		//           │ │
		//           │★│        ★ 대표점 ST_PointOnSurface (126.98050, 37.56550) ← 영역 안
		//           │ │
		//           │ │   ●    ● 무게중심 ST_Centroid     (126.98287, 37.56287) ← 영역 밖(빈 구석)
		//   37.561  │ └───────────────────┐
		//           │                     │
		//   37.560  └─────────────────────┘
		//        126.980 126.981         126.990    경도
		List<Position> lShape = ring(126.980, 37.560, 126.990, 37.560, 126.990, 37.561,
				126.981, 37.561, 126.981, 37.570, 126.980, 37.570, 126.980, 37.560);
		SiteBoundary boundary = new SiteBoundary(List.of(List.of(lShape)));

		// 실행(When): 대표점을 계산한다
		GeometryMetrics metrics = calculator.measure(boundary).orElseThrow();

		// 준비(Given): 같은 ㄴ자를 JTS 로 만든다(좌표는 경도, 위도 순서)
		GeometryFactory factory = new GeometryFactory();
		Coordinate[] coordinates = lShape.stream().map(p -> new Coordinate(p.lng(), p.lat()))
				.toArray(Coordinate[]::new);
		Polygon expected = factory.createPolygon(coordinates);

		// 검증(Then): 대표점이 폴리곤 안(경계 포함)에 있어야 한다
		assertThat(expected.covers(factory.createPoint(new Coordinate(metrics.lng(), metrics.lat()))))
				.as("대표점이 ㄴ자 폴리곤 안에 있는가").isTrue();
	}

	// 모양 검사(고리 닫힘 · 점 4개 이상 · 좌표 범위)는 통과하지만 도형으로 성립하지 않는 영역들
	static Stream<Arguments> invalidBoundaries() {
		// 1) 나비 모양: 선이 가운데(126.979, 37.567)에서 스스로 엇갈린다 (리뷰 재현값)
		SiteBoundary bowtie = new SiteBoundary(List.of(List.of(ring(126.978, 37.566, 126.980, 37.568,
				126.978, 37.568, 126.980, 37.566, 126.978, 37.566))));
		// 2) 구멍이 바깥 경계 밖: 시청 직사각형의 구멍(두 번째 고리)이 경도 +0.1 떨어진 곳에 있다
		SiteBoundary holeOutside = new SiteBoundary(List.of(List.of(cityHallRectangle().get(0),
				ring(127.0785, 37.5665, 127.0795, 37.5665, 127.0795, 37.5670, 127.0785, 37.5670, 127.0785, 37.5665))));
		// 3) 겹치는 두 구역: 시청 직사각형과, 그것을 경도로 반쯤 옮긴 직사각형을 한 MultiPolygon 에 넣는다
		SiteBoundary overlapping = new SiteBoundary(List.of(cityHallRectangle(),
				List.of(ring(126.9790, 37.5660, 126.9810, 37.5660, 126.9810, 37.5675, 126.9790, 37.5675, 126.9790, 37.5660))));
		return Stream.of(
				Arguments.of("스스로 엇갈리는 나비 모양", bowtie),
				Arguments.of("바깥 경계 밖에 있는 구멍", holeOutside),
				Arguments.of("서로 겹치는 두 구역", overlapping));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidBoundaries")
	void 도형으로_성립하지_않는_영역은_계산하지_않고_빈_결과를_돌려준다(String description, SiteBoundary boundary) {
		// 실행(When): 면적과 대표점을 계산한다
		Optional<GeometryMetrics> metrics = calculator.measure(boundary);

		// 검증(Then): PostGIS 가 유효하지 않다고 보는 도형이므로 계산 결과가 없어야 한다 (서비스가 400 으로 바꾼다)
		assertThat(metrics).as(description).isEmpty();
	}

	@Test
	void 떨어진_두_구역의_면적은_각_구역_면적의_합과_같다() {
		// 준비(Given): 시청 근처 직사각형 A, 그리고 멀리 떨어진 같은 크기의 직사각형 B(경도 +0.1)
		//   (개략도. 비율은 맞지 않는다)
		//
		//   위도
		//   37.5675  ┌──┐                                  ┌──┐
		//            │ A│                                  │ B│     A: 경도 126.9780~126.9800, 위도 37.5660~37.5675 (약 2.95ha)
		//   37.5660  └──┘                                  └──┘     B: 경도 127.0780~127.0800 (A 와 같은 크기, 경도 +0.1° ≈ 8.8km)
		//         126.978 126.980                    127.078 127.080     경도
		//            ◀──────────── 0.1° ────────────▶
		//
		//   기대: A 와 B 를 합친 MULTIPOLYGON 의 면적 = 면적(A) + 면적(B)  (서로 겹치지 않아 그대로 합쳐진다)
		List<List<Position>> far = List.of(ring(127.0780, 37.5660, 127.0800, 37.5660, 127.0800, 37.5675,
				127.0780, 37.5675, 127.0780, 37.5660));
		SiteBoundary first = new SiteBoundary(List.of(cityHallRectangle()));
		SiteBoundary second = new SiteBoundary(List.of(far));
		SiteBoundary both = new SiteBoundary(List.of(cityHallRectangle(), far));

		// 실행(When): 각각 따로, 그리고 합쳐서(MULTIPOLYGON) 면적을 계산한다
		BigDecimal firstArea = calculator.measure(first).orElseThrow().areaHa();
		BigDecimal secondArea = calculator.measure(second).orElseThrow().areaHa();
		BigDecimal bothArea = calculator.measure(both).orElseThrow().areaHa();

		// 검증(Then): 합친 면적 = 각 면적의 합. 소수 둘째 자리 반올림 오차 0.02 이내
		assertThat(bothArea).isCloseTo(firstArea.add(secondArea), org.assertj.core.data.Offset.offset(new BigDecimal("0.02")));
	}
}
