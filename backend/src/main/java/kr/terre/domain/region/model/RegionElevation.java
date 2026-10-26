package kr.terre.domain.region.model;

import java.math.BigDecimal;

/** 저장된 지역 고도 통계. 수치의 null은 자료 없음이며, 0m와 음수는 그대로 보존한다. */
public record RegionElevation(String regionCode, BigDecimal minM, BigDecimal maxM, BigDecimal meanM,
		int cells, String source) {
}
