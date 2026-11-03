package kr.terre.domain.assessment.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 원본의 거리 구간과 기존 우선그룹 규칙. 거리 감쇠나 새로운 점수를 만들지 않는다. */
public final class HexMapRules {
    private HexMapRules() {}
    public enum Distance { NO_DATA, BEYOND, INSIDE, WITHIN }
    public enum Location { HIGH, MID, ND }
    public enum Reason { INSIDE, SPECIES, NEAR, NONE, NO_LAYER }
    public enum Group { FIRST, CHECK, REFERENCE, INCALCULABLE, NOT_RELEVANT }
    public record Grouping(Group group, Integer product, boolean noLocation) {}
    public record CellResult(String id, Location location, Reason reason, Distance distance, Integer band, Integer nearM, boolean species) {}
    public record PressureRule(String code, String name, String level, String levelLabel, Integer score, Map<Location, Grouping> byLocation) {}

    /**
     * 보호지역까지 거리(nearestM)·종 기록 유무(species)로 위치 민감도(HIGH/MID/ND)를 정한다. 사업장 하나짜리
     * 판정(IssuePriorityRules 등)과 핵사곤 칸 판정({@link #cell})이 이 규칙을 같이 쓴다.
     *
     * @param nearMThresholdM MID 로 볼 거리 상한(m). 핵사곤 칸은 hex.near_km, 진단은 analysis.core_radius_km 를 쓴다
     *                        — 호출하는 쪽의 설정이 서로 다르기 때문에 이 값을 직접 받는다.
     */
    public static Location location(Double nearestM, boolean species, boolean protectedLayer, double nearMThresholdM) {
        Double d = protectedLayer ? nearestM : null;
        return d != null && d == 0 || species ? Location.HIGH
                : d != null && d <= nearMThresholdM ? Location.MID : Location.ND;
    }

    public static CellResult cell(String id, Double nearestM, boolean species, boolean protectedLayer, HexSettings settings) {
        Double d = protectedLayer ? nearestM : null;
        Location loc = location(nearestM, species, protectedLayer, settings.nearKm() * 1000);
        Reason reason = d != null && d == 0 ? Reason.INSIDE : species ? Reason.SPECIES
                : loc == Location.MID ? Reason.NEAR : protectedLayer ? Reason.NONE : Reason.NO_LAYER;
        if (!protectedLayer) return new CellResult(id, loc, reason, Distance.NO_DATA, null, null, species);
        if (d != null && d == 0) return new CellResult(id, loc, reason, Distance.INSIDE, 0, 0, species);
        if (d != null) for (int i = 0; i < settings.bandsKm().size(); i++) {
            if (d <= settings.bandsKm().get(i) * 1000) return new CellResult(id, loc, reason, Distance.WITHIN,
                    i + 1, (int) Math.max(10, Math.ceil(d / 10) * 10), species);
        }
        return new CellResult(id, loc, reason, Distance.BEYOND, settings.bandsKm().size() + 1, null, species);
    }

    public static List<PressureRule> pressures(HexMapRepository.Context c, HexSettings s) {
        return c.pressures().stream().map(p -> {
            Map<Location, Grouping> by = new LinkedHashMap<>();
            for (Location loc : Location.values()) by.put(loc, group(p.level(), c.levelScores().getOrDefault(p.level(), 0),
                    loc, c.locationScores().getOrDefault(loc.name(), 0), c.matrix(), s));
            return new PressureRule(p.code(), p.name(), p.level(), p.levelLabel(), p.score(), by);
        }).toList();
    }

    /**
     * 압력 하나의 수준(level)·점수(score)와 위치 민감도(loc)를 대조표(matrix)·설정(s)에 맞춰 확인 우선 그룹으로 바꾼다.
     * 이슈의 확인 우선 그룹을 구할 때(IssuePriorityRules)도 압력 하나씩 이 로직을 그대로 재사용한다.
     */
    public static Grouping group(String level, int score, Location loc, int locationScore,
                                  Map<String, Map<String, String>> matrix, HexSettings s) {
        if ("NA".equals(level)) return new Grouping(Group.NOT_RELEVANT, null, false);
        if (level == null || "ND".equals(level)) return new Grouping(Group.INCALCULABLE, null, false);
        String cell = matrix.getOrDefault(level, Map.of()).get(loc.name());
        if (loc == Location.ND) return new Grouping(cell != null ? Group.valueOf(cell)
                : score >= s.noLocationFirstMin() ? Group.FIRST : score >= s.noLocationCheckMin() ? Group.CHECK : Group.REFERENCE, null, true);
        int product = score * locationScore;
        return new Grouping(cell != null ? Group.valueOf(cell) : product >= s.firstMin() ? Group.FIRST
                : product >= s.checkMin() ? Group.CHECK : Group.REFERENCE, product, false);
    }

    public static Map<String, Map<Group, Integer>> groups(List<PressureRule> rules, List<CellResult> cells) {
        Map<String, Map<Group, Integer>> result = new LinkedHashMap<>();
        for (var rule : rules) {
            Map<Group, Integer> counts = new LinkedHashMap<>();
            for (Group group : Group.values()) {
                int n = (int) cells.stream().filter(c -> rule.byLocation().get(c.location()).group() == group).count();
                if (n > 0) counts.put(group, n);
            }
            result.put(rule.code(), counts);
        }
        return result;
    }
}
