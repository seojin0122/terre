package kr.terre.domain.site.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 사업장. 대표 위치(lat, lng)와 영역(boundary, 없을 수 있음)을 가진다. */
public record Site(Long id, long orgId, String name, double lat, double lng, String industryCode,
		BigDecimal areaHa, SiteBoundary boundary, String energySource, String activityNote,
		String processText, String scaleText, String materialText, String regionCode,
		String locationLevel, Integer priorityFirst, Integer priorityCheck) {

	/** 최근 진단 표시가 없는 기존 생성·수정 경로와의 호환 생성자. 요약은 조회 전용이다. */
	public Site(Long id, long orgId, String name, double lat, double lng, String industryCode,
			BigDecimal areaHa, SiteBoundary boundary, String energySource, String activityNote,
			String processText, String scaleText, String materialText, String regionCode) {
		this(id, orgId, name, lat, lng, industryCode, areaHa, boundary, energySource, activityNote,
				processText, scaleText, materialText, regionCode, null, null, null);
	}

	public Site(Long id, long orgId, String name, double lat, double lng, String industryCode,
			BigDecimal areaHa, SiteBoundary boundary, String energySource, String activityNote,
			String processText, String scaleText, String materialText) {
		this(id, orgId, name, lat, lng, industryCode, areaHa, boundary, energySource, activityNote,
				processText, scaleText, materialText, null);
	}

	private static final BigDecimal MAX_AREA_HA = new BigDecimal("99999999.99");

	public Site {
		if (areaHa != null) {
			if (areaHa.signum() < 0 || areaHa.compareTo(MAX_AREA_HA) > 0) {
				throw new IllegalArgumentException("면적은 0~99,999,999.99ha 범위여야 합니다.");
			}
			// 큰 음수 지수의 미소값도 큰 정수를 만들지 않고 0.00으로 반올림한다.
			areaHa = areaHa.compareTo(new BigDecimal("0.005")) < 0
					? new BigDecimal("0.00") : areaHa.setScale(2, RoundingMode.HALF_UP);
		}
	}
}
