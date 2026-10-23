package kr.terre.domain.site.model;

import java.math.BigDecimal;

/** 사업장. 대표 위치(lat, lng)와 영역(boundary, 없을 수 있음)을 가진다. */
public record Site(Long id, long orgId, String name, double lat, double lng, String industryCode,
		BigDecimal areaHa, SiteBoundary boundary, String energySource, String activityNote,
		String processText, String scaleText, String materialText) {
}
