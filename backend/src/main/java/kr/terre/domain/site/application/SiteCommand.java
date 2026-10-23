package kr.terre.domain.site.application;

import java.math.BigDecimal;
import kr.terre.domain.site.model.SiteBoundary;

/** 사업장 등록 명령. */
public record SiteCommand(String name, double lat, double lng, String industryCode, BigDecimal areaHa,
		SiteBoundary boundary, String energySource, String activityNote, String processText,
		String scaleText, String materialText) {
}
