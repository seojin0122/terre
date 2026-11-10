package kr.terre.renewal.monitor.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 고객 프로젝트의 모니터링 대시보드(기능명세 29행)와 중간 보고서(30행)에 쓰는 값.
 *
 * @param contractStatus 고객사의 실행 계약 상태. ACTIVE 일 때만 KPI · 측정값을 바꿀 수 있다
 * @param from           보는 기간 시작 연월(없으면 처음부터), to 는 끝 연월(없으면 끝까지)
 */
public record MonitoringView(long projectId, String orgName, String regionName, String startMonth, String contractStatus,
                             String from, String to, List<Kpi> kpis, List<IndicatorOption> indicatorOptions,
                             List<ActivityOption> activities) {

    /**
     * KPI 하나와 기간 안 측정값(연월 순), 기간 안 마지막 측정값 기준 성과.
     *
     * @param changeRate  기준선 대비 변화율(0.12 = 12%). 계산할 수 없으면 null
     * @param achievement 목표 대비 달성률(1.0 = 달성). 계산할 수 없으면 null
     */
    public record Kpi(long id, String name, String unit, String activityCode, String activityName, BigDecimal baseline,
                      String baselineMonth, BigDecimal target, String targetMonth, List<String> indicatorCodes, String note,
                      List<Value> values, Value latest, Double changeRate, Double achievement) {
    }

    /** source: DIRECT(직접 입력) · CSV */
    public record Value(String month, BigDecimal value, String source, String note) {
    }

    /** 모니터링으로 채우는 근거항목(대조표 07, evidence_rule = monitor) */
    public record IndicatorOption(String code, String framework, String name) {
    }

    public record ActivityOption(String code, String name, String groupName) {
    }
}
