package kr.terre.domain.site.application;

import java.math.BigDecimal;
import kr.terre.domain.site.model.SiteBoundary;

/**
 * 사업장 등록 · 수정 명령.
 * lat · lng 가 Double 인 이유: 영역(boundary)이 있으면 위치는 서버가 영역에서 계산하므로 요청에서 빠질(null) 수 있다.
 * 영역이 없을 때는 요청 변환(SiteRequest.toCommand)이 위치를 필수로 확인하므로 여기까지 null 이 오지 않는다.
 */
public record SiteCommand(String name, Double lat, Double lng, String industryCode, BigDecimal areaHa,
		SiteBoundary boundary, String energySource, String activityNote, String processText,
		String scaleText, String materialText, String sidoCode, String sggCode) {
	public SiteCommand(String name, Double lat, Double lng, String industryCode, BigDecimal areaHa,
			SiteBoundary boundary, String energySource, String activityNote, String processText,
			String scaleText, String materialText) {
		this(name, lat, lng, industryCode, areaHa, boundary, energySource, activityNote, processText,
				scaleText, materialText, null, null);
	}
}
