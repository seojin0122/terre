package kr.terre.domain.report.infrastructure.export;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 저장된 국제 업종 연계의 출력 문구. 매핑 후보나 압력 결과를 다시 조회·산정하지 않는다. */
final class ReportTexts {
    static final String PRESSURE_REFERENCE_NOTE = "국제 업종 연결을 갱신해도 압력·발전원 값은 새로 산정하지 않습니다. 압력 결과는 진단에 사용한 업종-압력 대조표를 따릅니다.";

    private ReportTexts() {}

    static List<String> mappingLines(Object value) {
        if (!(value instanceof Map<?, ?> mapping)) return List.of();
        String status = switch (String.valueOf(mapping.get("status"))) {
            case "AUTO_MAPPED" -> "자동 연결";
            case "REQUIRES_ACTIVITY_DETAIL" -> "사업활동 확인 필요";
            case "UNMAPPED" -> "연결 자료 없음";
            default -> "연결 상태 정보 없음";
        };
        List<String> lines = new ArrayList<>();
        lines.add(ReportLabels.nz(mapping.get("edition")) + " · " + status);
        for (Map<String, Object> candidate : ReportLabels.maps(mapping.get("candidates"))) {
            lines.add(ReportLabels.nz(candidate.get("code")) + " · " + ReportLabels.nz(candidate.get("title")));
        }
        if (Boolean.TRUE.equals(mapping.get("requiresActivityDetail"))) {
            lines.add("실제 사업활동 확인 후 최종 코드를 정합니다. 후보 전체를 유지합니다.");
        }
        Map<String, Object> provenance = ReportLabels.map(mapping.get("provenance"));
        if (provenance.get("label") != null) lines.add("연계 버전: " + provenance.get("label"));
        if (provenance.get("versionId") != null) lines.add("연계 버전 번호: " + provenance.get("versionId"));
        if (provenance.get("fileSha256") != null) lines.add("자료 SHA-256: " + provenance.get("fileSha256"));
        ReportLabels.map(provenance.get("sources")).entrySet().stream().sorted(Map.Entry.comparingByKey())
                .filter(entry -> entry.getValue() != null)
                .forEach(entry -> lines.add(entry.getKey() + ": " + entry.getValue()));
        return List.copyOf(lines);
    }
}
