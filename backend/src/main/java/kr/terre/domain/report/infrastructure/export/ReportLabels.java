package kr.terre.domain.report.infrastructure.export;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** 저장된 보고서 값을 출력할 때 쓰는 표기. 현재 기준표를 읽거나 충족 여부를 다시 계산하지 않는다. */
final class ReportLabels {
    static final Map<String, String> STATE = Map.of("SECURED", "확보완료", "OBTAINABLE", "확보가능", "CORP_INPUT", "기업입력");
    static final Map<String, String> STATUS = Map.of("FULFILLED", "충족", "EXPLAINED", "설명 완료", "OPEN", "미충족");
    static final Map<String, String> ISSUE_GROUP = Map.of("FIRST", "우선 확인", "CHECK", "확인", "REFERENCE", "참고", "INCALCULABLE", "산정 불가");
    static final Map<String, String> EXPLANATION = Map.of("NOT_MATERIAL", "해당 없음(중요하지 않음)",
            "NOT_MEASURABLE", "측정 불가", "ESTIMATE", "추정값(Potential)");
    static final Map<String, String> VERIFICATION = Map.of("PREDICTED", "Potential", "POTENTIAL", "Potential", "VERIFIED", "Verified");
    static final Map<String, String> LEVEL = Map.of("VH", "매우 높음", "H", "높음", "M", "보통", "L", "낮음", "VL", "매우 낮음",
            "NA", "연관 없음", "ND", "데이터 없음");
    static final Map<String, String> TABLE_KIND = Map.of("INDUSTRY_PRESSURE", "업종-압력 대조표",
            "ISSUE_ACTIVITY", "이슈-활동 대조표", "FRAMEWORK_INDICATOR", "공시 지표 대조표");
    static final String NO_DATA = "데이터 없음";

    private ReportLabels() {}

    static String nz(Object value) { return value == null ? NO_DATA : String.valueOf(value); }

    static String of(Map<String, String> labels, Object key) {
        return key == null ? "" : labels.getOrDefault(String.valueOf(key), String.valueOf(key));
    }

    static String km(Object meters) {
        if (!(meters instanceof Number number)) return NO_DATA;
        return number.doubleValue() == 0 ? "안쪽" : String.format(Locale.ROOT, "%.1f km", number.doubleValue() / 1000);
    }

    static String ha(Object squareMeters) {
        if (!(squareMeters instanceof Number number)) return NO_DATA;
        double hectares = number.doubleValue() / 10_000;
        return String.format(Locale.ROOT, "%.1f ha(%s)", hectares, km2(hectares));
    }

    static String siteArea(Object hectares) {
        if (!(hectares instanceof Number number)) return NO_DATA;
        double value = number.doubleValue();
        String display = value == Math.rint(value) ? String.format(Locale.ROOT, "%,.0f", value)
                : String.format(Locale.ROOT, "%,.2f", value);
        return display + " ha(" + km2(value) + ")";
    }

    private static String km2(double hectares) {
        BigDecimal value = BigDecimal.valueOf(hectares).movePointLeft(2).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
        boolean tiny = value.signum() == 0 && hectares > 0;
        return (tiny ? "0.001" : value.toPlainString()) + " km²" + (tiny ? " 미만" : "");
    }

    static String withoutFraction(Object time) {
        return time == null ? NO_DATA : String.valueOf(time).replaceAll("\\.\\d+(Z|[+-]\\d{2}(?::?\\d{2})?)?$", "$1");
    }

    /** 새 추정값의 방법·가정을 각각 보존하고, 예전 저장본의 합쳐진 reason도 잃지 않는다. */
    static String explanation(Map<String, Object> explanation) {
        String prefix = of(EXPLANATION, explanation.get("kind"));
        if (!"ESTIMATE".equals(explanation.get("kind"))) {
            return prefix + ": " + nz(explanation.get("reason"))
                    + (present(explanation.get("plan")) ? " / 개선 계획: " + explanation.get("plan") : "");
        }
        List<String> details = new ArrayList<>();
        if (present(explanation.get("method"))) details.add("산출 방법: " + explanation.get("method"));
        if (present(explanation.get("assumption"))) details.add("가정: " + explanation.get("assumption"));
        if (present(explanation.get("reason"))) details.add("사유: " + explanation.get("reason"));
        return prefix + ": " + nz(explanation.get("estimateValue"))
                + (details.isEmpty() ? "" : " / " + String.join(" / ", details));
    }

    static Object evidenceValue(Map<String, Object> evidence) {
        if (present(evidence.get("valueText"))) return evidence.get("valueText");
        Object number = evidence.get("valueNum");
        if (number == null) return evidence.get("valueText");
        String value = number instanceof BigDecimal decimal ? decimal.toPlainString() : String.valueOf(number);
        return value + (present(evidence.get("unit")) ? " " + evidence.get("unit") : "");
    }

    static boolean present(Object value) { return value != null && !String.valueOf(value).isBlank(); }

    static List<Map<String, Object>> sites(Map<String, Object> indicator) { return maps(indicator.get("sites")); }

    static String assessmentTables(Map<String, Object> site) {
        return maps(site.get("assessmentTableVersions")).stream()
                .map(version -> nz(version.get("label"))
                        + (version.get("dataVersion") == null ? "" : " · " + version.get("dataVersion"))
                        + (version.get("refDate") == null ? "" : " · 기준일 " + version.get("refDate")))
                .collect(Collectors.joining(" / "));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    static List<Map<String, Object>> maps(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        return list.stream().filter(Map.class::isInstance).map(ReportLabels::map).toList();
    }

    static List<?> list(Object value) { return value instanceof List<?> list ? list : List.of(); }

    /** 새 저장본은 진단 당시 집계와 상세 목록의 기록 여부를 구분하고, 옛 저장본의 목록 계약은 유지한다. */
    static Number protectedAreaCount(Map<String, Object> site) {
        if (Boolean.FALSE.equals(site.get("protectedLayer"))) return null;
        if (site.containsKey("protectedWithinCore")) {
            return site.get("protectedWithinCore") instanceof Number count ? count : null;
        }
        return site.get("protectedAreas") instanceof List<?> ? maps(site.get("protectedAreas")).size() : null;
    }
}
