package kr.terre.domain.reference.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** 판정표를 바탕으로 화면에서 안내할 최소 점수를 구한다. 실제 그룹 판정은 판정표를 사용한다. */
public final class PriorityThresholds {
    private PriorityThresholds() {}

    public static Map<String, Integer> of(CompanyWorkbookData.Rules rules) {
        Map<String, Integer> thresholds = new LinkedHashMap<>();
        rules.matrix().forEach((pressure, locations) -> {
            Integer pressureScore = rules.levelScores().get(pressure);
            if (pressureScore == null || pressureScore <= 0) {
                return;
            }
            locations.forEach((location, group) -> {
                String suffix = switch (group) {
                    case "FIRST" -> "first_min";
                    case "CHECK" -> "check_min";
                    default -> null;
                };
                if (suffix == null) {
                    return;
                }
                if ("ND".equals(location)) {
                    thresholds.merge("priority.no_location." + suffix, pressureScore, Math::min);
                } else {
                    Integer locationScore = rules.locationScores().get(location);
                    if (locationScore != null && locationScore > 0) {
                        thresholds.merge("priority." + suffix, pressureScore * locationScore, Math::min);
                    }
                }
            });
        });
        return Map.copyOf(thresholds);
    }
}
