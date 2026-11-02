package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PressureAssessmentRulesTest {

    @Test
    void 대조표_행을_압력_결과로_그대로_옮긴다() {
        // 준비(Given): 업종-압력 대조표에 CLIMATE(H3,0.600)·WATER(M2,0.300) 두 행이 있다.
        // 대조표는 (버전,업종,압력) 기본키라 업종 하나의 한 압력에는 행이 하나뿐이다.
        var matrix = List.of(
                new PressureAssessmentRules.IndustryPressureRow("35112", "CLIMATE", "H3", new BigDecimal("0.600")),
                new PressureAssessmentRules.IndustryPressureRow("35112", "WATER", "M2", new BigDecimal("0.300")));

        // 실행(When): 업종의 압력을 계산한다.
        var result = PressureAssessmentRules.assess(matrix);

        // 검증(Then): 합치거나 비교할 것 없이 대조표 값이 그대로 결과가 돼야 한다.
        assertThat(result).containsExactlyInAnyOrder(
                new PressureAssessmentRules.PressureResult("CLIMATE", "H3", new BigDecimal("0.600")),
                new PressureAssessmentRules.PressureResult("WATER", "M2", new BigDecimal("0.300")));
    }

    @Test
    void 대조표에_행이_없으면_빈_결과를_돌려준다() {
        // 준비(Given)+실행(When): 업종-압력 대조표에 아무 행도 없다(업종을 못 찾았거나 대조표에 자료가 없는 경우).
        var result = PressureAssessmentRules.assess(List.of());

        // 검증(Then): 빈 리스트여야 한다.
        assertThat(result).isEmpty();
    }

    @Test
    void 데이터없음과_연관없음은_점수_null과_수준_그대로_옮긴다() {
        // 준비(Given): CLIMATE 는 "데이터없음"(ND, 점수 null), WATER 는 "연관없음"(NA, 점수 null)이다.
        var matrix = List.of(
                new PressureAssessmentRules.IndustryPressureRow("35112", "CLIMATE", "ND", null),
                new PressureAssessmentRules.IndustryPressureRow("35112", "WATER", "NA", null));

        // 실행(When): 업종의 압력을 계산한다.
        var result = PressureAssessmentRules.assess(matrix);

        // 검증(Then): 점수가 없다고 "낮음" 등으로 바뀌면 안 되고, 수준·점수(null) 그대로 나와야 한다.
        assertThat(result).containsExactlyInAnyOrder(
                new PressureAssessmentRules.PressureResult("CLIMATE", "ND", null),
                new PressureAssessmentRules.PressureResult("WATER", "NA", null));
    }

    @Test
    void 발전원_선택이_해당_압력을_덮어쓴다() {
        // 준비(Given): 업종 계산으로 나온 기본 결과는 CLIMATE(L2,0.200)·WATER(M2,0.300) 두 개다.
        var baseResults = List.of(
                new PressureAssessmentRules.PressureResult("CLIMATE", "L2", new BigDecimal("0.200")),
                new PressureAssessmentRules.PressureResult("WATER", "M2", new BigDecimal("0.300")));
        // 준비(Given): 사업장이 고른 발전원은 "COAL"(석탄)이다.
        var energySourceCode = "COAL";
        // 준비(Given): 발전원 대조표에는 COAL 이 CLIMATE 압력에 대해 H4(점수0.800)를 갖는 행 하나만 있다.
        var energyMatrix = List.of(
                new PressureAssessmentRules.EnergySourceRow("COAL", "CLIMATE", "H4", new BigDecimal("0.800")));

        // 실행(When): 기본 결과에 발전원 값을 덮어씌운다.
        var result = PressureAssessmentRules.applyEnergySourceOverride(baseResults, energySourceCode, energyMatrix);

        // 검증(Then): CLIMATE 는 업종 계산값(L2,0.200) 대신 발전원 값(H4,0.800)으로 완전히 교체돼야 한다.
        // WATER 는 발전원 대조표에 일치하는 행이 없으므로 기본 결과(M2,0.300) 그대로 남아야 한다.
        assertThat(result).containsExactlyInAnyOrder(
                new PressureAssessmentRules.PressureResult("CLIMATE", "H4", new BigDecimal("0.800")),
                new PressureAssessmentRules.PressureResult("WATER", "M2", new BigDecimal("0.300")));
    }

    @Test
    void 발전원_선택이_없으면_기본_결과를_그대로_돌려준다() {
        // 준비(Given): 업종 계산으로 나온 기본 결과는 CLIMATE(L2,0.200) 하나다.
        var baseResults = List.of(
                new PressureAssessmentRules.PressureResult("CLIMATE", "L2", new BigDecimal("0.200")));
        // 준비(Given): 사업장이 발전원을 고르지 않아서 energySourceCode 가 null 이다.
        String energySourceCode = null;
        // 준비(Given): 발전원 대조표에는 다른 발전원(COAL) 행이 있지만, 선택된 발전원이 없으므로 쓰이면 안 된다.
        var energyMatrix = List.of(
                new PressureAssessmentRules.EnergySourceRow("COAL", "CLIMATE", "H4", new BigDecimal("0.800")));

        // 실행(When): 발전원 선택 없이 덮어쓰기를 호출한다.
        var result = PressureAssessmentRules.applyEnergySourceOverride(baseResults, energySourceCode, energyMatrix);

        // 검증(Then): energySourceCode 가 null 이면 발전원 대조표를 전혀 쓰지 않고 baseResults 를 그대로 돌려줘야 한다.
        assertThat(result)
                .containsExactly(new PressureAssessmentRules.PressureResult("CLIMATE", "L2", new BigDecimal("0.200")));
    }
}
