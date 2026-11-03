package kr.terre.domain.assessment.model;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 이슈 하나가 여러 압력(pressure)에 걸릴 때 그 이슈의 "확인 우선 그룹"을 정하는 규칙.
 *
 * <p>이슈에 걸린 압력 중 NA 를 뺀 실제 수준(ND 포함) 중 가장 높은(점수가 가장 큰) 압력 하나를 대표로 고르고,
 * 그 압력 하나로만 {@link HexMapRules#group} 을 한 번 호출해 이슈의 확인 우선 그룹을 정한다. 실제 수준이 하나도
 * 없고 ND 만 있으면 ND 를 대표로 쓴다. 연결된 압력이 없거나 전부 NA 면 NA 로 판정한다(NOT_RELEVANT). 대표를 고를 때
 * 점수가 같으면 대조표 순서상(pressuresInOrder 의 순서) 먼저 나온 압력을 남긴다.
 */
public final class IssuePriorityRules {
    private IssuePriorityRules() {}

    /** 이슈에 걸린 압력 하나. HexMapRules.group 이 받는 level·score 그대로다. */
    public record PressureInput(String pressureCode, String level, int score) {}

    /** 이슈 하나의 정의. 위치 참고 문구도 진단 당시 근거에 함께 보존한다. */
    public record IssueDefinition(String issueCode, String name, List<String> pressureCodes, String locationNote) {
        public IssueDefinition(String issueCode, String name, List<String> pressureCodes) {
            this(issueCode, name, pressureCodes, null);
        }
    }

    /**
     * 이슈의 확인 우선 그룹 판정 결과. pressureCode·pressureLevel 은 대표로 뽑힌 압력의 코드·수준이다
     * (연결 압력이 없거나 전부 NA 면 pressureCode=null·pressureLevel="NA", 실제 수준 없이 ND 만 있으면
     * pressureCode 는 그 ND 압력의 코드·pressureLevel="ND"). 근거 문구(evidenceOf)가 어느 압력이 이
     * 그룹을 만들었는지 표시할 때 pressureCode 를 쓴다.
     */
    public record IssuePriority(HexMapRules.Group group, String pressureCode, String pressureLevel, Integer product,
            boolean noLocation) {}

    /**
     * 이슈에 걸린 압력들(pressuresInOrder) 중 대표 압력 하나를 골라, 위치 민감도(location)·대조표(matrix)·
     * 설정(settings)에 맞춰 이슈의 확인 우선 그룹을 한 번만 판정한다.
     *
     * @param pressuresInOrder 이슈에 걸린 압력들(대조표 순서로 이미 정렬된 것, 빈 목록이면 NA 로 판정)
     * @param location         위치 민감도(HIGH/MID/ND). ND 면 위치 정보가 없다는 뜻이다.
     * @param locationScore    위치 민감도 점수(HexMapRules.group 에 그대로 넘긴다)
     * @param matrix           압력 수준×위치 수준 → 확인 우선 그룹 대조표(priority_matrix)
     * @param settings         firstMin/checkMin/noLocationFirstMin/noLocationCheckMin 임계값을 담은 설정
     * @return 이슈의 확인 우선 그룹 판정 결과(항상 값이 있다, null 을 돌려주지 않는다)
     */
    public static IssuePriority classify(List<PressureInput> pressuresInOrder, HexMapRules.Location location,
            int locationScore, Map<String, Map<String, String>> matrix, HexSettings settings) {
        PressureInput representative = representative(pressuresInOrder);
        String code = representative == null ? null : representative.pressureCode();
        String level = representative == null ? "NA" : representative.level();
        int score = representative == null ? 0 : representative.score();
        HexMapRules.Grouping grouping = HexMapRules.group(level, score, location, locationScore, matrix, settings);
        return new IssuePriority(grouping.group(), code, level, grouping.product(), grouping.noLocation());
    }

    /**
     * NA 를 뺀 실제 수준 중 점수가 가장 큰 압력을 대표로 고른다. 실제 수준이 없고 ND 만 있으면 가장 먼저 나온
     * ND 압력을 대표로 쓴다. 연결된 압력이 없거나 전부 NA 면 null(호출하는 쪽에서 NA 로 본다).
     */
    private static PressureInput representative(List<PressureInput> pressuresInOrder) {
        PressureInput best = null;
        PressureInput ndFallback = null;
        for (PressureInput pressure : pressuresInOrder) {
            if ("NA".equals(pressure.level())) continue;
            if (pressure.level() == null || "ND".equals(pressure.level())) {
                if (ndFallback == null) ndFallback = pressure;
                continue;
            }
            if (best == null || pressure.score() > best.score()) best = pressure;
        }
        return best != null ? best : ndFallback;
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
        // 이슈에 걸린 압력인데 계산 결과가 없으면(있어선 안 되지만) 조용히 빼지 않고 ND 로 본다.
        return issues.stream()
                .map(issue -> {
                    List<PressureInput> pressures = issue.pressureCodes().stream()
                            .map(code -> {
                                PressureAssessmentRules.PressureResult r = resultByCode.get(code);
                                return r == null ? new PressureInput(code, "ND", 0)
                                        : new PressureInput(r.pressureCode(), r.level(),
                                                pressureLevelScores.getOrDefault(r.level(), 0));
                            })
                            .toList();
                    IssuePriority priority = classify(pressures, location, locationScore, matrix, settings);
                    return new IssueResult(issue.issueCode(), issue.name(), priority);
                })
                .toList();
    }
}
