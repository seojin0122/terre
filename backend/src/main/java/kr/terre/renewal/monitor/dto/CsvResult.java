package kr.terre.renewal.monitor.dto;

import java.util.List;

/**
 * 표준 CSV(항목 또는 지점, 연월, 측정값) 올리기 결과. 틀린 행이 하나라도 있으면 아무것도 저장하지 않는다.
 *
 * @param saved      저장했는지
 * @param rows       저장한 행 수
 * @param kpis       값이 들어간 KPI 수
 * @param errors     틀린 행(앞 50개), errorCount 는 전체 수
 */
public record CsvResult(boolean saved, int rows, int kpis, List<RowError> errors, int errorCount) {

    public record RowError(int row, String reason) {
    }
}
