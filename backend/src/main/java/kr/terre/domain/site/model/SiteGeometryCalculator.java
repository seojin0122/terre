package kr.terre.domain.site.model;

import java.util.Optional;

/** 영역의 면적과 대표점을 계산하는 포트. 구현은 infrastructure 에 둔다. */
public interface SiteGeometryCalculator {

	/**
	 * 영역의 면적과 대표점을 계산한다.
	 * 도형으로 성립하지 않는 영역(선이 스스로 엇갈림, 구멍이 바깥 경계 밖, 구역끼리 겹침 등)이면 빈 Optional 을 돌려준다.
	 */
	Optional<GeometryMetrics> measure(SiteBoundary boundary);
}
