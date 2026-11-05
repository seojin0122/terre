package kr.terre.domain.report.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** 기존 항목 판정을 바꾸지 않고 TNFD 근거항목을 LEAP의 네 단계로 묶는다. */
public final class ReportLeapSummary {
    private static final List<String> STAGES = List.of("L", "E", "A", "P");
    private static final Map<String, String> NAMES = Map.of(
            "L", "Locate 위치 파악",
            "E", "Evaluate 의존 · 영향 진단",
            "A", "Assess 리스크 · 기회 평가",
            "P", "Prepare 대응 · 공시 준비");

    private ReportLeapSummary() {}

    /** 공시 기준과 기업·사업장 범위를 확인한 호출자가 TNFD 항목의 동일 판정 결과를 전달한다. */
    public record Indicator(String leapStage, String disclosureCode, boolean fulfilled) {}

    /** 면적 목록의 한 칸이 사업장 한 곳이며, null은 미입력이고 숫자 0은 입력된 면적이다. */
    public static Map<String, Object> create(List<Indicator> indicators, List<BigDecimal> siteAreas) {
        Objects.requireNonNull(indicators, "TNFD 항목 목록이 필요합니다.");
        Objects.requireNonNull(siteAreas, "사업장 면적 목록이 필요합니다.");
        List<Map<String, Object>> stages = STAGES.stream().map(code -> {
            var items = indicators.stream().filter(indicator -> hasStage(indicator.leapStage(), code)).toList();
            Map<String, Object> stage = new LinkedHashMap<>();
            stage.put("code", code);
            stage.put("name", NAMES.get(code));
            stage.put("disclosures", items.stream().map(Indicator::disclosureCode).distinct().toList());
            stage.put("total", items.size());
            stage.put("fulfilled", (int) items.stream().filter(Indicator::fulfilled).count());
            stage.put("value", "L".equals(code) ? locateValue(siteAreas) : null);
            // E/A/P는 확정된 별도 수치가 없으므로 0을 넣지 않고 null로 남긴다.
            return Collections.unmodifiableMap(stage);
        }).toList();
        return Map.of("basis", "TNFD 권고안 기준 요약", "stages", stages);
    }

    private static boolean hasStage(String stages, String code) {
        return stages != null && List.of(stages.split("[·,\\s]+")).contains(code);
    }

    private static String locateValue(List<BigDecimal> siteAreas) {
        if (siteAreas.isEmpty()) return "등록된 사업장 없음";
        long withArea = siteAreas.stream().filter(Objects::nonNull).count();
        if (withArea == 0) return "사업장 " + siteAreas.size() + "곳 · 면적 입력 전";
        BigDecimal hectares = siteAreas.stream().filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        String area = "면적 합계 " + areaLabel(hectares);
        if (withArea < siteAreas.size()) area += " (면적을 적은 " + withArea + "곳)";
        return "사업장 " + siteAreas.size() + "곳 · " + area;
    }

    private static String areaLabel(BigDecimal hectares) {
        String number = hectares.stripTrailingZeros().scale() <= 0
                ? String.format(Locale.ROOT, "%,d", hectares.toBigIntegerExact())
                : String.format(Locale.ROOT, "%,.2f", hectares);
        BigDecimal squareKm = hectares.movePointLeft(2).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
        boolean tiny = squareKm.signum() == 0 && hectares.signum() > 0;
        String km2 = (tiny ? "0.001" : squareKm.toPlainString()) + " km²" + (tiny ? " 미만" : "");
        return number + " ha(" + km2 + ")";
    }
}
