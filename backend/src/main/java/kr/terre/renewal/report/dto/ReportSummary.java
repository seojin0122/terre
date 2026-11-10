package kr.terre.renewal.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.util.List;

/**
 * 보고서 화면: 공시 기준 하나의 대응률 · 근거항목별 근거 · LEAP 요약.
 * 대응률(coverage) 필드는 따로 묶지 않고 이 응답과 같은 높이에 펼쳐서 내보낸다.
 *
 * @param leap  TNFD LEAP 요약 표(TNFD 권고안 기준)
 * @param scope 이 값들을 계산한 보고서 범위
 */
public record ReportSummary(@JsonUnwrapped Coverage coverage, String version, List<IndicatorRow> indicators, Leap leap,
                            String formula, @JsonInclude(JsonInclude.Include.NON_NULL) ReportScope scope) {
    public ReportSummary(Coverage coverage, String version, List<IndicatorRow> indicators, Leap leap, String formula) {
        this(coverage, version, indicators, leap, formula, null);
    }
}
