package kr.terre.renewal.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/**
 * 보고서 스냅샷. 내보내기를 요청한 시점의 값을 JSON 으로 report_snapshot.data 에 저장하고,
 * PDF·Excel 은 이 저장본으로만 만든다. 그래서 원본 데이터가 나중에 바뀌어도 내보낸 보고서는 그대로다.
 *
 * @param generatedAt 기준 시점 (yyyy.MM.dd HH:mm)
 * @param site        첨부 지도의 사업장. 이전 단일 사업장 스냅샷과의 호환용으로 유지한다.
 * @param sources     데이터 출처 문장
 * @param sites       보고서 범위의 사업장 상세(기업 전체면 모든 사업장). 이전 스냅샷에는 없을 수 있다.
 * @param scope       보고서 범위. 이전 스냅샷에는 없으며, 없으면 site 와 상관없이 사업장 보고서로 읽지 않는다.
 */
public record ReportSnapshot(String generatedAt, OrgSummary org, FrameworkInfo framework, Coverage coverage,
                             List<IndicatorRow> indicators, Leap leap, List<TableVersion> tableVersions,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> site, List<String> sources,
                             List<Map<String, Object>> sites, @JsonInclude(JsonInclude.Include.NON_NULL) ReportScope scope) {
}
