package kr.terre.domain.site.infrastructure;

import kr.terre.domain.site.model.GeometryMetrics;
import kr.terre.domain.site.model.SiteBoundary;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import org.springframework.stereotype.Component;

/** PostGIS 로 면적과 대표점을 계산하는 어댑터. (RED 뼈대: 아직 구현 없음) */
@Component
public class PostgisSiteGeometryCalculator implements SiteGeometryCalculator {

	@Override
	public GeometryMetrics measure(SiteBoundary boundary) {
		throw new UnsupportedOperationException();
	}
}
