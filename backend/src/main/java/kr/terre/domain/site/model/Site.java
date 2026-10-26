package kr.terre.domain.site.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 사업장. 대표 위치(lat, lng)와 영역(boundary, 없을 수 있음)을 가진다. */
public record Site(Long id, long orgId, String name, double lat, double lng, String industryCode,
		BigDecimal areaHa, SiteBoundary boundary, String energySource, String activityNote,
		String processText, BigDecimal scaleM2, String materialText) {

	private static final BigDecimal MAX_AREA_HA = new BigDecimal("99999999.99");
	// 규모(㎡) 상한: DB 칸 NUMERIC(14,2) 이 담을 수 있는 가장 큰 값
	private static final BigDecimal MAX_SCALE_M2 = new BigDecimal("999999999999.99");
	// 이보다 작으면 소수 둘째 자리로 반올림해도 0.00
	private static final BigDecimal HALF_CENT = new BigDecimal("0.005");

	public Site {
		if (areaHa != null) {
			if (areaHa.signum() < 0 || areaHa.compareTo(MAX_AREA_HA) > 0) {
				throw new IllegalArgumentException("면적은 0~99,999,999.99ha 범위여야 합니다.");
			}
			// 큰 음수 지수의 미소값도 큰 정수를 만들지 않고 0.00으로 반올림한다.
			areaHa = areaHa.compareTo(HALF_CENT) < 0
					? new BigDecimal("0.00") : areaHa.setScale(2, RoundingMode.HALF_UP);
		}
		// 규모(㎡)도 면적처럼 범위를 확인하고 DB 와 같이 소수 둘째 자리로 반올림한다. 비어 있으면 0 으로 바꾸지 않고 그대로 둔다.
		if (scaleM2 != null) {
			if (scaleM2.signum() < 0 || scaleM2.compareTo(MAX_SCALE_M2) > 0) {
				throw new IllegalArgumentException("규모는 0~999,999,999,999.99㎡ 범위여야 합니다.");
			}
			scaleM2 = scaleM2.compareTo(HALF_CENT) < 0
					? new BigDecimal("0.00") : scaleM2.setScale(2, RoundingMode.HALF_UP);
		}
	}
}
