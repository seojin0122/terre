package kr.terre.domain.assessment.model;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 이슈 하나가 여러 압력(pressure)에 걸릴 때 그 이슈의 "확인 우선 그룹"을 정하는 규칙.
 *
 * <p>이슈에 걸린 압력 각각을 {@link HexMapRules#group} 으로 판정한 뒤, 그중 가장 심각한(= {@link HexMapRules.Group}
 * 선언 순서가 가장 앞선) 그룹을 이슈의 확인 우선 그룹으로 채택한다. 여러 압력이 동점으로 가장 심각한 그룹을 만들면
 * 대조표 순서상(pressuresInOrder 의 순서) 먼저 나온 압력을 남긴다.
 */
public final class IssuePriorityRules {
    private IssuePriorityRules() {}

    /** 이슈에 걸린 압력 하나. HexMapRules.group 이 받는 level·score 그대로다. */
    public record PressureInput(String pressureCode, String level, int score) {}

    /** 이슈 하나의 정의: 코드·이름·이어진 압력 코드들(issue_type.pressure_codes, 이미 순서가 있는 배열). */
    public record IssueDefinition(String issueCode, String name, List<String> pressureCodes) {}

    /**
     * 이슈의 확인 우선 그룹 판정 결과. pressureLevel 은 그 그룹을 만든(채택된) 압력의 수준이라서,
     * 여러 압력 중 어떤 압력이 이 그룹을 만들었는지 나중에 추적할 수 있다.
     */
    public record IssuePriority(HexMapRules.Group group, String pressureLevel, Integer product, boolean noLocation) {}

    /**
     * 이슈에 걸린 압력들(pressuresInOrder)을 위치 민감도(location)·대조표(matrix)·설정(settings)에 맞춰 판정하고,
     * 그중 가장 심각한 그룹을 이슈의 확인 우선 그룹으로 돌려준다.
     *
     * @param pressuresInOrder 이슈에 걸린 압력들(대조표 순서로 이미 정렬된 것)
     * @param location         위치 민감도(HIGH/MID/ND). ND 면 위치 정보가 없다는 뜻이다.
     * @param locationScore    위치 민감도 점수(HexMapRules.group 에 그대로 넘긴다)
     * @param matrix           압력 수준×위치 수준 → 확인 우선 그룹 대조표(priority_matrix)
     * @param settings         firstMin/checkMin/noLocationFirstMin/noLocationCheckMin 임계값을 담은 설정
     * @return 이슈의 확인 우선 그룹 판정 결과
     */
    public static IssuePriority classify(List<PressureInput> pressuresInOrder, HexMapRules.Location location,
            int locationScore, Map<String, Map<String, String>> matrix, HexSettings settings) {
        IssuePriority worst = null;
        for (PressureInput pressure : pressuresInOrder) {
            HexMapRules.Grouping grouping = HexMapRules.group(pressure.level(), pressure.score(), location,
                    locationScore, matrix, settings);
            // ordinal 이 작을수록 더 심각하다(FIRST < CHECK < REFERENCE < INCALCULABLE < NOT_RELEVANT).
            // 엄격한 '<' 비교라 동점이면 먼저 나온(대조표 순서상 앞선) 압력이 그대로 남는다.
            if (worst == null || grouping.group().ordinal() < worst.group().ordinal()) {
                worst = new IssuePriority(grouping.group(), pressure.level(), grouping.product(), grouping.noLocation());
            }
        }
        return worst;
    }

    /** 이슈 하나의 확인 우선 그룹 판정 결과(코드·이름과 함께). */
    public record IssueResult(String issueCode, String name, IssuePriority priority) {}

    /**
     * 이슈 종류 전체(issues)를, 사업장의 압력 계산 결과(pressureResults)와 위치 민감도(location)에 맞춰
     * 한 번에 판정한다. 이슈마다 {@link #classify} 를 호출하는 조합 로직이다.
     *
     * @param issues              이슈 종류 전체(정렬 순서대로, {@link AssessmentRepository#issueDefinitionsInOrder})
     * @param pressureResults     사업장의 압력 13개 계산 결과({@link PressureAssessmentRules#assess})
     * @param pressureLevelScores 압력 수준(코드)별 점수(pressure_level.score). 결과에 없는 수준은 0으로 본다.
     * @param location            사업장의 위치 민감도
     * @param locationScore       위치 민감도 점수
     * @param matrix              압력 수준×위치 수준 → 확인 우선 그룹 대조표(priority_matrix)
     * @param settings            firstMin/checkMin/noLocationFirstMin/noLocationCheckMin 임계값을 담은 설정
     * @return 이슈별 확인 우선 그룹 판정 결과(issues 순서 그대로)
     */
    public static List<IssueResult> classifyAll(List<IssueDefinition> issues,
            List<PressureAssessmentRules.PressureResult> pressureResults, Map<String, Integer> pressureLevelScores,
            HexMapRules.Location location, int locationScore, Map<String, Map<String, String>> matrix,
            HexSettings settings) {
        // 1) 압력 코드 -> 계산 결과로 미리 꺼내 둔다(이슈마다 다시 훑지 않도록).
        Map<String, PressureAssessmentRules.PressureResult> resultByCode = pressureResults.stream()
                .collect(Collectors.toMap(PressureAssessmentRules.PressureResult::pressureCode, r -> r));

        // 2) 이슈마다, 걸린 압력 코드들을 계산 결과로 바꿔(PressureInput) classify 를 호출한다.
        // 이슈에 걸린 압력인데 계산 결과가 없는 경우(있어선 안 되지만) 는 건너뛴다.
        return issues.stream()
                .map(issue -> {
                    List<PressureInput> pressures = issue.pressureCodes().stream()
                            .map(resultByCode::get)
                            .filter(Objects::nonNull)
                            .map(r -> new PressureInput(r.pressureCode(), r.level(),
                                    pressureLevelScores.getOrDefault(r.level(), 0)))
                            .toList();
                    IssuePriority priority = classify(pressures, location, locationScore, matrix, settings);
                    return new IssueResult(issue.issueCode(), issue.name(), priority);
                })
                .toList();
    }
}
