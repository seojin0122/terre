package kr.terre.domain.assessment.model;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 진단 당시 이슈 순서로 추천을 고정하고, 그 결과만 묶어 보여 준다. 현재 기준표로 재계산하지 않는다. */
public final class ActionRecommendations {
    private ActionRecommendations() {}

    public record Issue(String code, String name, String group, String groupName) {}
    public record Candidate(String activityCode, String issueCode, String name, String groupName,
            String mitigationStep, String difficulty, String effect, String ecosystem, String description,
            String execAvailable, BigDecimal fitScore) {}
    public record Recommendation(String activityCode, String issueCode, String issueName, String issueGroup,
            String issueGroupName, String name, String groupName, String mitigationStep, String difficulty,
            String effect, String ecosystem, String description, String execAvailable, int rank, BigDecimal fitScore) {}
    public record Activity(String code, String name, String mitigationStep, String difficulty, String effect,
            String ecosystem, String description, String execAvailable) {}
    public record Group(String code, String name, String issueCode, String issueName, String issueGroup,
            String issueGroupName, String effect, String difficulty, List<String> steps, List<Activity> activities) {}

    /** 그룹순 이슈 안에서 효과 내림→난이도 오름→코드 순. 같은 활동은 가장 앞선 이슈에 한 번만 남긴다. */
    public static List<Recommendation> rank(List<Issue> issuesInOrder, List<Candidate> candidates) {
        Map<String, List<Candidate>> byIssue = new LinkedHashMap<>();
        for (Candidate candidate : candidates) {
            byIssue.computeIfAbsent(candidate.issueCode(), ignored -> new ArrayList<>()).add(candidate);
        }
        List<Recommendation> result = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Issue issue : issuesInOrder) {
            if (!recommendable(issue.group())) continue;
            List<Candidate> rows = new ArrayList<>(byIssue.getOrDefault(issue.code(), List.of()));
            rows.sort(Comparator.comparingInt((Candidate row) -> -scale(row.effect()))
                    .thenComparingInt(row -> scale(row.difficulty())).thenComparing(Candidate::activityCode));
            for (Candidate row : rows) {
                if (used.add(row.activityCode())) {
                    result.add(new Recommendation(row.activityCode(), issue.code(), issue.name(), issue.group(),
                            issue.groupName(), row.name(), row.groupName(), row.mitigationStep(), row.difficulty(),
                            row.effect(), row.ecosystem(), row.description(), row.execAvailable(), result.size() + 1,
                            row.fitScore()));
                }
            }
        }
        return List.copyOf(result);
    }

    /** 구분 문자가 들어간 그룹 이름도 충돌하지 않도록 이슈와 이름을 각각 보관한다. */
    private record GroupKey(String issue, String name) {}

    public static List<Group> groups(List<Recommendation> recommendations) {
        Map<GroupKey, List<Recommendation>> grouped = new LinkedHashMap<>();
        for (Recommendation row : recommendations) {
            grouped.computeIfAbsent(new GroupKey(row.issueCode(), row.groupName()), ignored -> new ArrayList<>()).add(row);
        }
        List<Group> result = new ArrayList<>();
        for (List<Recommendation> rows : grouped.values()) {
            Recommendation first = rows.get(0);
            // 선택된 값이 null인 Stream.max/min은 예외가 나므로 행을 고른 뒤 nullable 속성을 읽는다.
            String effect = rows.stream().max(Comparator.comparingInt(row -> scale(row.effect())))
                    .map(Recommendation::effect).orElse(null);
            String difficulty = rows.stream().min(Comparator.comparingInt(row -> difficultyOrder(row.difficulty())))
                    .map(Recommendation::difficulty).orElse(null);
            List<String> steps = rows.stream().map(Recommendation::mitigationStep).filter(Objects::nonNull).distinct().toList();
            List<Activity> activities = rows.stream().map(row -> new Activity(row.activityCode(), row.name(),
                    row.mitigationStep(), row.difficulty(), row.effect(), row.ecosystem(), row.description(), row.execAvailable())).toList();
            result.add(new Group(first.groupName(), first.groupName(), first.issueCode(), first.issueName(),
                    first.issueGroup(), first.issueGroupName(), effect, difficulty, steps, activities));
        }
        return List.copyOf(result);
    }

    /** 동률은 진단 때 정한 순서를 유지한다. 조회자의 정렬 변경은 저장된 결과를 바꾸지 않는다. */
    public static List<Group> sorted(List<Group> groups, String sort) {
        Comparator<Group> order = switch (sort) {
            case "effect" -> Comparator.comparingInt(group -> -scale(group.effect()));
            case "difficulty" -> Comparator.comparingInt(group -> difficultyOrder(group.difficulty()));
            default -> Comparator.comparingInt(group -> groupOrder(group.issueGroup()));
        };
        return groups.stream().sorted(order).toList();
    }

    public static boolean recommendable(String group) {
        return "FIRST".equals(group) || "CHECK".equals(group) || "REFERENCE".equals(group);
    }

    public static int scale(String value) {
        if (value == null) return 0;
        return switch (value.trim()) { case "높음" -> 3; case "보통" -> 2; case "낮음" -> 1; default -> 0; };
    }

    private static int difficultyOrder(String value) { return scale(value) == 0 ? 9 : scale(value); }
    private static int groupOrder(String group) {
        if (group == null) return 9;
        return switch (group) { case "FIRST" -> 0; case "CHECK" -> 1; case "REFERENCE" -> 2; default -> 9; };
    }
}
