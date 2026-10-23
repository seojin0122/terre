package kr.terre.domain.site.infrastructure;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import kr.terre.domain.site.model.GeometryMetrics;
import kr.terre.domain.site.model.Position;
import kr.terre.domain.site.model.SiteBoundary;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** PostGIS 로 면적과 대표점을 계산하는 어댑터. 변환과 질의만 하고 업무 판단은 하지 않는다. */
@Component
@RequiredArgsConstructor
public class PostgisSiteGeometryCalculator implements SiteGeometryCalculator {

	// 한 번의 질의로 면적(㎡ -> ha)과 대표점(위도, 경도)을 모두 구한다.
	// 값은 ?1 파라미터로만 넘긴다. SRID 4326 = 위경도 좌표계, ::geography 로 캐스팅해야 면적이 ㎡ 로 나온다.
	private static final String QUERY = """
			select ST_Area(g::geography) / 10000.0, ST_Y(ST_PointOnSurface(g)), ST_X(ST_PointOnSurface(g))
			from (select ST_SetSRID(ST_GeomFromText(?1), 4326) as g) t
			""";

	// 데이터베이스에 질의를 보내는 JPA 도구 (생성자는 Lombok 이 만든다)
	private final EntityManager entityManager;

	@Override
	public GeometryMetrics measure(SiteBoundary boundary) {
		// 1) 영역을 WKT(문자로 쓴 도형 표기) MULTIPOLYGON 문자열 하나로 바꾼다
		String wkt = toWkt(boundary);
		// 2) 질의를 실행한다. 한 행에 [면적(ha), 위도, 경도] 세 값이 들어 있다
		Object[] row = (Object[]) entityManager.createNativeQuery(QUERY)
				.setParameter(1, wkt)
				.getSingleResult();
		// 3) 면적은 DB 가 준 숫자를 BigDecimal 로 바꾸고 소수 둘째 자리까지 반올림한다(site.area_ha NUMERIC(10,2))
		BigDecimal areaHa = new BigDecimal(row[0].toString()).setScale(2, RoundingMode.HALF_UP);
		// 4) 위도, 경도는 double 로 꺼내 결과로 돌려준다
		return new GeometryMetrics(areaHa, ((Number) row[1]).doubleValue(), ((Number) row[2]).doubleValue());
	}

	// 폴리곤 -> 고리 -> 점 순으로 괄호를 겹쳐 "MULTIPOLYGON (((경도 위도, ...)), ...)" 모양을 만든다
	private static String toWkt(SiteBoundary boundary) {
		// 폴리곤마다 "(고리, 고리)" 로 만들어 쉼표로 잇는다
		String polygons = boundary.polygons().stream()
				.map(rings -> rings.stream()
						.map(PostgisSiteGeometryCalculator::ringToWkt)
						.collect(Collectors.joining(", ", "(", ")")))
				.collect(Collectors.joining(", "));
		// 전체를 MULTIPOLYGON 으로 감싼다
		return "MULTIPOLYGON (" + polygons + ")";
	}

	// 고리 하나를 "(경도 위도, 경도 위도, ...)" 로 만든다. 이미 닫혀 있으므로 점을 더하지 않는다
	private static String ringToWkt(List<Position> ring) {
		return ring.stream()
				// Locale.ROOT 로 소수점을 항상 점(.)으로 쓴다(나라 설정에 따라 쉼표가 되는 것을 막는다)
				.map(p -> String.format(Locale.ROOT, "%s %s", p.lng(), p.lat()))
				.collect(Collectors.joining(", ", "(", ")"));
	}
}
