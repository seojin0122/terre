package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import kr.terre.domain.assessment.model.PressureAssessmentRules.PressureResult;
import org.junit.jupiter.api.Test;

class IssuePriorityRulesTest {

    static HexSettings settings() { return new HexSettings(9, 6, 1, 5, List.of(1d, 3d, 5d), 10, 5, 4, 3); }

    @Test
    void 압력_하나짜리_이슈는_HexMapRules_group과_같은_결과가_나온다() {
        // 준비(Given): 이슈가 압력 하나(level "H", score 5)에만 걸려 있고, 위치는 HIGH(위치 점수 3)다.
        // 대조표(priority_matrix)에는 일치하는 행이 없어서(matrix 가 빈 맵) 임계값으로 판정된다.
        var pressures = List.of(new IssuePriorityRules.PressureInput("P1", "H", 5));
        var location = HexMapRules.Location.HIGH;
        int locationScore = 3;
        Map<String, Map<String, String>> matrix = Map.of();
        var settings = settings();

        // 실행(When): 이슈의 확인 우선 그룹을 구한다. 압력이 하나뿐이므로 HexMapRules.group 을 직접 부른 것과 같아야 한다.
        var result = IssuePriorityRules.classify(pressures, location, locationScore, matrix, settings);
        // expected 는 같은 입력으로 HexMapRules.group 을 직접 불러서 만든 값이다(product = 5*3 = 15 >= firstMin(10) → FIRST).
        var expected = HexMapRules.group("H", 5, location, locationScore, matrix, settings);

        // 검증(Then): 그룹·압력수준·위치없음여부가 HexMapRules.group 결과와 같아야 하고, 대표 압력 코드(P1)도 남아야 한다
        // (근거 문구(evidenceOf)가 어떤 압력이 이 그룹을 만들었는지 표시할 때 쓴다).
        assertThat(result.group()).isEqualTo(expected.group()).isEqualTo(HexMapRules.Group.FIRST);
        assertThat(result.pressureCode()).isEqualTo("P1");
        assertThat(result.pressureLevel()).isEqualTo("H");
        assertThat(result.product()).isEqualTo(expected.product());
        assertThat(result.noLocation()).isEqualTo(expected.noLocation()).isFalse();
    }

    @Test
    void 압력이_여러개면_가장_심각한_그룹을_채택하고_그_압력의_수준을_남긴다() {
        // 준비(Given): 이슈가 압력 두 개에 걸려 있다. P1(level "L", score 2) 은 product=2*3=6 으로 CHECK(>=checkMin5, <firstMin10),
        // P2(level "H", score 5) 는 product=5*3=15 로 FIRST(>=firstMin10) 가 된다. 위치는 HIGH(위치 점수 3).
        var pressures = List.of(
                new IssuePriorityRules.PressureInput("P1", "L", 2),
                new IssuePriorityRules.PressureInput("P2", "H", 5));
        var location = HexMapRules.Location.HIGH;
        int locationScore = 3;
        Map<String, Map<String, String>> matrix = Map.of();
        var settings = settings();

        // 실행(When): 이슈의 확인 우선 그룹을 구한다.
        var result = IssuePriorityRules.classify(pressures, location, locationScore, matrix, settings);

        // 검증(Then): FIRST(P2) 가 CHECK(P1) 보다 더 심각하므로 FIRST 가 채택돼야 하고,
        // 그 그룹을 만든 압력(P2)의 수준 "H" 가 결과의 pressureLevel 로 남아야 한다.
        assertThat(result.group()).isEqualTo(HexMapRules.Group.FIRST);
        assertThat(result.pressureLevel()).isEqualTo("H");
        assertThat(result.product()).isEqualTo(15);
        assertThat(result.noLocation()).isFalse();
    }

    @Test
    void 가장_심각한_그룹을_만드는_압력이_동점이면_대조표_순서상_먼저_나온_압력을_남긴다() {
        // 준비(Given): P1·P2 둘 다 FIRST(product=15)로 동점이다. pressuresInOrder 는 이미 대조표 순서(P1, P2)로 들어온다.
        var pressures = List.of(
                new IssuePriorityRules.PressureInput("P1", "H", 5),
                new IssuePriorityRules.PressureInput("P2", "H", 5));
        var location = HexMapRules.Location.HIGH;
        int locationScore = 3;
        Map<String, Map<String, String>> matrix = Map.of();
        var settings = settings();

        // 실행(When): 이슈의 확인 우선 그룹을 구한다.
        var result = IssuePriorityRules.classify(pressures, location, locationScore, matrix, settings);

        // 검증(Then): 동점이면 대조표 순서상 먼저 나온 압력(P1)의 수준이 남아야 한다.
        assertThat(result.group()).isEqualTo(HexMapRules.Group.FIRST);
        assertThat(result.pressureLevel()).isEqualTo("H");
    }

    @Test
    void 압력이_전부_연관없음이거나_데이터없음이면_더_심각한_쪽이_채택된다() {
        // 준비(Given): 이슈에 걸린 압력 둘 다 "연관없음"(NA) 이다. HexMapRules 규칙상 NA 는 항상 NOT_RELEVANT 로 판정된다.
        var 전부_NA = List.of(
                new IssuePriorityRules.PressureInput("P1", "NA", 0),
                new IssuePriorityRules.PressureInput("P2", "NA", 0));
        var location = HexMapRules.Location.HIGH;
        int locationScore = 3;
        Map<String, Map<String, String>> matrix = Map.of();
        var settings = settings();

        // 실행(When) - 사례 1: 전부 NA 인 이슈의 확인 우선 그룹을 구한다.
        var 전부_NA_결과 = IssuePriorityRules.classify(전부_NA, location, locationScore, matrix, settings);

        // 검증(Then) - 사례 1: 전부 NA 면 NOT_RELEVANT 가 나와야 하고, 대표 압력이 없으므로 pressureCode 는 null 이다.
        assertThat(전부_NA_결과.group()).isEqualTo(HexMapRules.Group.NOT_RELEVANT);
        assertThat(전부_NA_결과.pressureCode()).isNull();
        assertThat(전부_NA_결과.pressureLevel()).isEqualTo("NA");

        // 준비(Given) - 사례 2: 압력 하나는 "연관없음"(NA), 다른 하나는 "데이터없음"(ND) 이다.
        // HexMapRules 규칙상 NA→NOT_RELEVANT(ordinal 4), ND→INCALCULABLE(ordinal 3) 이고, ordinal 이 작을수록 더 심각하다.
        var NA와_ND_섞임 = List.of(
                new IssuePriorityRules.PressureInput("P1", "NA", 0),
                new IssuePriorityRules.PressureInput("P2", "ND", 0));

        // 실행(When) - 사례 2: NA 와 ND 가 섞인 이슈의 확인 우선 그룹을 구한다.
        var 섞인_결과 = IssuePriorityRules.classify(NA와_ND_섞임, location, locationScore, matrix, settings);

        // 검증(Then) - 사례 2: 더 심각한 쪽인 INCALCULABLE 이 채택돼야 하고, 그 압력(P2)의 코드·수준("ND")이 남아야 한다.
        assertThat(섞인_결과.group()).isEqualTo(HexMapRules.Group.INCALCULABLE);
        assertThat(섞인_결과.pressureCode()).isEqualTo("P2");
        assertThat(섞인_결과.pressureLevel()).isEqualTo("ND");
    }

    @Test
    void 연결압력이_없으면_NA로_판정한다() {
        // 준비(Given): 이슈에 걸린 압력이 하나도 없다(빈 목록).
        var location = HexMapRules.Location.HIGH;
        int locationScore = 3;
        Map<String, Map<String, String>> matrix = Map.of();
        var settings = settings();

        // 실행(When): 빈 연결 압력 목록으로 확인 우선 그룹을 구한다.
        var result = IssuePriorityRules.classify(List.of(), location, locationScore, matrix, settings);

        // 검증(Then): priority 가 null 이 아니라 NA(NOT_RELEVANT) 로 판정돼야 한다.
        assertThat(result).isNotNull();
        assertThat(result.group()).isEqualTo(HexMapRules.Group.NOT_RELEVANT);
        assertThat(result.pressureLevel()).isEqualTo("NA");
    }

    @Test
    void 같은_그룹으로_묶이면_점수가_더_높은_압력을_대표로_남긴다() {
        // 준비(Given): 대조표(priority_matrix)가 H·VH 둘 다 위치 HIGH 에서 같은 그룹(FIRST)으로 직접 지정한다.
        // 대조표 순서상 H(점수4) 가 VH(점수5) 보다 먼저 나오지만, 실제 수준이 더 높은 쪽은 VH 다.
        var pressures = List.of(
                new IssuePriorityRules.PressureInput("P1", "H", 4),
                new IssuePriorityRules.PressureInput("P2", "VH", 5));
        var location = HexMapRules.Location.HIGH;
        int locationScore = 3;
        Map<String, Map<String, String>> matrix = Map.of(
                "H", Map.of("HIGH", "FIRST"), "VH", Map.of("HIGH", "FIRST"));
        var settings = settings();

        // 실행(When)
        var result = IssuePriorityRules.classify(pressures, location, locationScore, matrix, settings);

        // 검증(Then): 그룹은 둘 다 FIRST 로 동점이지만, 대표 압력은 순서가 아니라 점수가 더 높은 VH 가 돼야 하고
        // product 도 VH 기준(5*3=15)으로 남아야 한다(H 기준 12 가 아니다).
        assertThat(result.group()).isEqualTo(HexMapRules.Group.FIRST);
        assertThat(result.pressureLevel()).isEqualTo("VH");
        assertThat(result.product()).isEqualTo(15);
    }

    @Test
    void 연결은_됐지만_계산결과가_없는_압력코드는_조용히_빼지_않고_데이터없음으로_본다() {
        // 준비(Given): 이슈가 "UNKNOWN" 압력 코드 하나에만 걸려 있는데, 그 압력의 계산 결과가 아예 없다
        // (있어선 안 되지만 — 예: 이슈-압력 연결표와 압력 기준표가 어긋난 경우).
        var issues = List.of(new IssuePriorityRules.IssueDefinition("ISSUE1", "이슈1", List.of("UNKNOWN")));
        var pressureResults = List.<PressureResult>of();
        Map<String, Integer> pressureLevelScores = Map.of();
        var location = HexMapRules.Location.HIGH;
        int locationScore = 3;
        Map<String, Map<String, String>> matrix = Map.of();
        var settings = settings();

        // 실행(When)
        var results = IssuePriorityRules.classifyAll(
                issues, pressureResults, pressureLevelScores, location, locationScore, matrix, settings);

        // 검증(Then): 연결 압력을 조용히 빼서 "연결 압력 없음"(NA) 으로 보지 않고, 데이터없음(ND, INCALCULABLE)으로 봐야 한다.
        assertThat(results).hasSize(1);
        assertThat(results.get(0).priority().group()).isEqualTo(HexMapRules.Group.INCALCULABLE);
        assertThat(results.get(0).priority().pressureLevel()).isEqualTo("ND");
    }

    @Test
    void 이슈종류_전체를_압력결과와_위치로_한번에_판정한다() {
        // 준비(Given): 이슈 종류는 두 개. ISSUE1 은 압력 P1 하나에, ISSUE2 는 압력 P1·P2 둘 다에 걸려 있다.
        var issues = List.of(
                new IssuePriorityRules.IssueDefinition("ISSUE1", "이슈 하나", List.of("P1")),
                new IssuePriorityRules.IssueDefinition("ISSUE2", "이슈 둘", List.of("P1", "P2")));
        // 준비(Given): 사업장의 압력 계산 결과. P1 은 수준 H, P2 는 수준 L이다(점수는 대조표 원본값이라 여기선 안 씀).
        var pressureResults = List.of(
                new PressureResult("P1", "H", null),
                new PressureResult("P2", "L", null));
        // 준비(Given): 압력 수준별 점수(pressure_level.score). H=4, L=2.
        Map<String, Integer> pressureLevelScores = Map.of("H", 4, "L", 2);
        var location = HexMapRules.Location.HIGH;
        int locationScore = 3;
        Map<String, Map<String, String>> matrix = Map.of();
        var settings = settings();

        // 실행(When): 이슈 전체를 한 번에 판정한다.
        var results = IssuePriorityRules.classifyAll(
                issues, pressureResults, pressureLevelScores, location, locationScore, matrix, settings);

        // 검증(Then): ISSUE1 은 P1(H,4) 하나뿐이라 product=4*3=12>=firstMin(10) 로 FIRST.
        // ISSUE2 는 P1(FIRST)과 P2(L,2,product=6,CHECK) 중 더 심각한 FIRST 가 채택돼야 한다.
        // 결과 순서는 issues 순서(ISSUE1, ISSUE2) 그대로다.
        assertThat(results).hasSize(2);
        assertThat(results.get(0).issueCode()).isEqualTo("ISSUE1");
        assertThat(results.get(0).priority().group()).isEqualTo(HexMapRules.Group.FIRST);
        assertThat(results.get(1).issueCode()).isEqualTo("ISSUE2");
        assertThat(results.get(1).priority().group()).isEqualTo(HexMapRules.Group.FIRST);
        assertThat(results.get(1).priority().pressureLevel()).isEqualTo("H");
    }
}
