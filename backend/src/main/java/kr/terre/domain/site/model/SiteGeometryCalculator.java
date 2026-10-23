package kr.terre.domain.site.model;

/** 영역의 면적과 대표점을 계산하는 포트. 구현은 infrastructure 에 둔다. */
public interface SiteGeometryCalculator {

	GeometryMetrics measure(SiteBoundary boundary);
}
