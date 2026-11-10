package kr.terre.renewal.monitor.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * KPI 등록 · 수정(기능명세 28행).
 *
 * @param activityCode   이 KPI 가 보는 활동(대조표 06 활동, 없으면 null)
 * @param baseline       기준선(측정 시작값), baselineMonth 는 그 연월(yyyy-MM)
 * @param target         목표치, targetMonth 는 목표 연월(없어도 됨)
 * @param indicatorCodes 이 KPI 로 채우는 모니터링 근거항목(대조표 07 에서 evidence_rule = monitor 인 근거항목 코드)
 */
public record KpiRequest(String name, String unit, String activityCode, BigDecimal baseline, String baselineMonth, BigDecimal target,
                         String targetMonth, List<String> indicatorCodes, String note) {
}
