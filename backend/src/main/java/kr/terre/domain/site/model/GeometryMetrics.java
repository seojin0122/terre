package kr.terre.domain.site.model;

import java.math.BigDecimal;

/** 영역에서 계산한 값: 면적(ha, 소수 둘째 자리)과 대표점(영역 안의 점). */
public record GeometryMetrics(BigDecimal areaHa, double lat, double lng) {
}
