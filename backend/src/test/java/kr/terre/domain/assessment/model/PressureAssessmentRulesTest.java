package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PressureAssessmentRulesTest {

    @Test
    void 업종_맵을_13개_전체로_돌려주며_없는_압력은_데이터없음이다() {
        // 준비(Given): 압력 기준은 P1·P2·P3 세 개(순서 고정)인데, 업종 대조표에는 P1 행 하나만 있다.
        var codes = List.of("P1", "P2", "P3");
        var industryMatrix = List.of(new PressureAssessmentRules.IndustryPressureRow("P1", "H", new BigDecimal("0.600")));

        // 실행(When): 발전원을 고르지 않고(energySourceCode=null) 압력을 계산한다.
        var result = PressureAssessmentRules.assess(codes, industryMatrix, null, List.of());

        // 검증(Then): 대조표에 없는 P2·P3 도 사라지지 않고 데이터없음(ND, 점수 null)으로 채워져야 하고,
        // 순서는 기준 목록(codes) 순서를 따라야 한다.
        assertThat(result).containsExactly(
                new PressureAssessmentRules.PressureResult("P1", "H", new BigDecimal("0.600")),
                new PressureAssessmentRules.PressureResult("P2", "ND", null),
                new PressureAssessmentRules.PressureResult("P3", "ND", null));
    }

    @Test
    void 발전원을_골랐으면_발전원_맵_전체로_바꾸고_거기_없는_압력도_데이터없음이다() {
        // 준비(Given): 업종 대조표엔 P1·P2 둘 다 VL 값이 있다.
        var codes = List.of("P1", "P2");
        var industryMatrix = List.of(
                new PressureAssessmentRules.IndustryPressureRow("P1", "VL", new BigDecimal("0.100")),
                new PressureAssessmentRules.IndustryPressureRow("P2", "VL", new BigDecimal("0.100")));
        // 준비(Given): 사업장이 고른 발전원(COAL)의 대조표엔 P1 행만 있다(H, 0.800). P2 행은 없다.
        var energyMatrix = List.of(new PressureAssessmentRules.EnergySourceRow("COAL", "P1", "H", new BigDecimal("0.800")));

        // 실행(When): 발전원 COAL 을 골라서 압력을 계산한다.
        var result = PressureAssessmentRules.assess(codes, industryMatrix, "COAL", energyMatrix);

        // 검증(Then): 발전원을 골랐으면 발전원 맵 전체로 완전히 바뀌어야 한다. P1 은 발전원 값(H,0.800)이고,
        // 발전원 맵에 없는 P2 는 업종 값(VL,0.100)으로 조용히 보충되면 안 되고 데이터없음(ND)이어야 한다.
        assertThat(result).containsExactly(
                new PressureAssessmentRules.PressureResult("P1", "H", new BigDecimal("0.800")),
                new PressureAssessmentRules.PressureResult("P2", "ND", null));
    }

    @Test
    void 발전원을_골랐어도_그_대조표가_완전히_비어있으면_업종_맵으로_돌아간다() {
        // 준비(Given): 업종 대조표엔 P1·P2 둘 다 VL 값이 있다.
        var codes = List.of("P1", "P2");
        var industryMatrix = List.of(
                new PressureAssessmentRules.IndustryPressureRow("P1", "VL", new BigDecimal("0.100")),
                new PressureAssessmentRules.IndustryPressureRow("P2", "VL", new BigDecimal("0.100")));
        // 준비(Given): 발전원(E_SELECT)을 골랐지만, 그 발전원의 활성 대조표 행이 하나도 없다(자료 자체가 없음).
        var energySourceCode = "E_SELECT";
        List<PressureAssessmentRules.EnergySourceRow> emptyEnergyMatrix = List.of();

        // 실행(When): 압력을 계산한다.
        var result = PressureAssessmentRules.assess(codes, industryMatrix, energySourceCode, emptyEnergyMatrix);

        // 검증(Then): 발전원 맵이 완전히 비었으면(행이 0개) 업종 맵으로 돌아가야 한다. P1·P2 전부 ND 가 되면 안 된다.
        assertThat(result).containsExactly(
                new PressureAssessmentRules.PressureResult("P1", "VL", new BigDecimal("0.100")),
                new PressureAssessmentRules.PressureResult("P2", "VL", new BigDecimal("0.100")));
    }

    @Test
    void 발전원을_안_골랐으면_업종_맵만_쓰고_발전원_자료는_무시한다() {
        // 준비(Given): 업종 대조표엔 P1 값(L,0.200)이 있다.
        var codes = List.of("P1");
        var industryMatrix = List.of(new PressureAssessmentRules.IndustryPressureRow("P1", "L", new BigDecimal("0.200")));
        // 준비(Given): energySourceCode 는 null(발전원 선택 안 함)인데, 발전원 대조표 자료는 있다(호출부가 안 걸러도 안전해야 함).
        var energyMatrix = List.of(new PressureAssessmentRules.EnergySourceRow("COAL", "P1", "H", new BigDecimal("0.800")));

        // 실행(When): energySourceCode=null 로 압력을 계산한다.
        var result = PressureAssessmentRules.assess(codes, industryMatrix, null, energyMatrix);

        // 검증(Then): 발전원을 고르지 않았으므로 energyMatrix 는 전혀 쓰이지 않고 업종 값만 나와야 한다.
        assertThat(result).containsExactly(new PressureAssessmentRules.PressureResult("P1", "L", new BigDecimal("0.200")));
    }

    @Test
    void 데이터없음과_연관없음_수준은_점수_null로_그대로_옮긴다() {
        // 준비(Given): 업종 대조표에 CLIMATE 는 "데이터없음"(ND, 점수 null), WATER 는 "연관없음"(NA, 점수 null)으로 저장돼 있다.
        var codes = List.of("CLIMATE", "WATER");
        var industryMatrix = List.of(
                new PressureAssessmentRules.IndustryPressureRow("CLIMATE", "ND", null),
                new PressureAssessmentRules.IndustryPressureRow("WATER", "NA", null));

        // 실행(When): 압력을 계산한다.
        var result = PressureAssessmentRules.assess(codes, industryMatrix, null, List.of());

        // 검증(Then): 저장된 수준(ND·NA)이 "낮음" 등으로 바뀌지 않고 그대로 나와야 한다.
        assertThat(result).containsExactly(
                new PressureAssessmentRules.PressureResult("CLIMATE", "ND", null),
                new PressureAssessmentRules.PressureResult("WATER", "NA", null));
    }
}
