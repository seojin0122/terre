package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class PressureAssessmentRulesTest {

    @Test
    void 연결된_국제업종이_1개면_대조표_값을_그대로_쓴다() {
        // 준비(Given): 대조표에는 A0111(기후)·A0111(수자원)·B0510(기후) 세 행이 있다.
        // B0510 은 이번 업종과 관련 없는 다른 국제 업종이라 걸러져야 한다.
        var matrix = List.of(
                new PressureAssessmentRules.IsicPressureRow("A0111", "CLIMATE", "H3", 60),
                new PressureAssessmentRules.IsicPressureRow("A0111", "WATER", "M2", 30),
                new PressureAssessmentRules.IsicPressureRow("B0510", "CLIMATE", "L1", 10));
        // 준비(Given): 이번 업종에는 국제 업종(ISIC4) 코드가 "A0111" 하나만 연결돼 있다.
        var linkedIsic4Codes = List.of("A0111");

        // 실행(When): 업종의 압력을 계산한다.
        var result = PressureAssessmentRules.assess(linkedIsic4Codes, matrix);

        // 검증(Then): 국제 업종이 1개뿐이므로 A0111 의 대조표 값(수준·점수)이 그대로 나와야 한다.
        // B0510 행은 연결되지 않은 국제 업종이므로 결과에 없어야 한다.
        assertThat(result).containsExactlyInAnyOrder(
                new PressureAssessmentRules.PressureResult("CLIMATE", "H3", 60),
                new PressureAssessmentRules.PressureResult("WATER", "M2", 30));
    }
}
