package kr.terre.domain.report.presentation;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import kr.terre.domain.report.application.ReportItemQueryService.Summary;

/**
 * GET /report/summary 의 응답. 필드 이름은 frontend/src/lib/api.ts 의 ReportSummary 와 같다.
 *
 * @param responseRate  대응률(met/totalItems, 0~1). 근거항목이 0개면 null(0 과 "데이터 없음"은 다르다)
 * @param evidenceClass 근거 3분류(SECURED · OBTAINABLE · CORP_INPUT)별 근거항목 수. 없는 분류는 0
 * @param updatedAt     마지막으로 근거가 바뀐 시각(ISO). 근거가 하나도 없으면 null
 */
public record ReportSummaryResponse(FrameworkView framework, long totalItems, long met, long explained, long unmet,
		Double responseRate, Map<String, Long> evidenceClass, OffsetDateTime updatedAt) {

	/** frontend 의 Framework 와 같은 이름(code · name · version). */
	public record FrameworkView(String code, String name, String version) {
	}

	public static ReportSummaryResponse of(Summary summary) {
		Map<String, Long> classes = new LinkedHashMap<>();
		classes.put("SECURED", summary.evidenceClassCounts().getOrDefault("SECURED", 0L));
		classes.put("OBTAINABLE", summary.evidenceClassCounts().getOrDefault("OBTAINABLE", 0L));
		classes.put("CORP_INPUT", summary.evidenceClassCounts().getOrDefault("CORP_INPUT", 0L));
		return new ReportSummaryResponse(
				new FrameworkView(summary.frameworkCode(), summary.frameworkName(), summary.frameworkVersion()),
				summary.totalItems(), summary.met(), summary.explained(), summary.unmet(), summary.responseRate(),
				classes, summary.updatedAt());
	}
}
