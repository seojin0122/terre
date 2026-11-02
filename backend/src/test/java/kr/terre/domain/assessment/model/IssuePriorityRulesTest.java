package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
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

        // 검증(Then): 그룹·압력수준·위치없음여부가 HexMapRules.group 결과와 같아야 한다.
        assertThat(result.group()).isEqualTo(expected.group()).isEqualTo(HexMapRules.Group.FIRST);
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

        // 검증(Then) - 사례 1: 전부 NA 면 NOT_RELEVANT 가 나와야 한다.
        assertThat(전부_NA_결과.group()).isEqualTo(HexMapRules.Group.NOT_RELEVANT);
        assertThat(전부_NA_결과.pressureLevel()).isEqualTo("NA");

        // 준비(Given) - 사례 2: 압력 하나는 "연관없음"(NA), 다른 하나는 "데이터없음"(ND) 이다.
        // HexMapRules 규칙상 NA→NOT_RELEVANT(ordinal 4), ND→INCALCULABLE(ordinal 3) 이고, ordinal 이 작을수록 더 심각하다.
        var NA와_ND_섞임 = List.of(
                new IssuePriorityRules.PressureInput("P1", "NA", 0),
                new IssuePriorityRules.PressureInput("P2", "ND", 0));

        // 실행(When) - 사례 2: NA 와 ND 가 섞인 이슈의 확인 우선 그룹을 구한다.
        var 섞인_결과 = IssuePriorityRules.classify(NA와_ND_섞임, location, locationScore, matrix, settings);

        // 검증(Then) - 사례 2: 더 심각한 쪽인 INCALCULABLE 이 채택돼야 하고, 그 압력(P2)의 수준 "ND" 가 남아야 한다.
        assertThat(섞인_결과.group()).isEqualTo(HexMapRules.Group.INCALCULABLE);
        assertThat(섞인_결과.pressureLevel()).isEqualTo("ND");
    }
}
