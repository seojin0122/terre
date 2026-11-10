package kr.terre.domain.report.infrastructure.export;

import java.util.List;
import java.util.Map;

/** 기업 전체 저장본을 읽되 sites가 없는 과거 단일 사업장 저장본도 그대로 출력한다. */
final class ReportSites {
    private ReportSites() {}

    static List<Map<String, Object>> from(Map<String, Object> snapshot) {
        if (snapshot.get("sites") instanceof List<?>) return ReportLabels.maps(snapshot.get("sites"));
        return snapshot.get("site") instanceof Map<?, ?> ? List.of(ReportLabels.map(snapshot.get("site"))) : List.of();
    }

    /** New snapshots carry an explicit scope; older snapshots keep their original corporate label. */
    static String scopeLine(Map<String,Object> snapshot) {
        Map<String,Object> scope=ReportLabels.map(snapshot.get("scope"));
        if("SITE".equals(scope.get("type"))) return "사업장 · "+ReportLabels.nz(scope.get("siteName"));
        return snapshot.get("sites") instanceof List<?> ? "기업 전체 · 등록 사업장 "+from(snapshot).size()+"곳" : "저장된 보고서 기준";
    }
}
