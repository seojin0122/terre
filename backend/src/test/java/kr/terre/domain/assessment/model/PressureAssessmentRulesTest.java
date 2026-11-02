package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PressureAssessmentRulesTest {

    @Test
    void 연결된_국제업종이_1개면_대조표_값을_그대로_쓴다() {
        // 준비(Given): 대조표에는 A0111(기후)·A0111(수자원)·B0510(기후) 세 행이 있다.
        // B0510 은 이번 업종과 관련 없는 다른 국제 업종이라 걸러져야 한다.
        var matrix = List.of(
                new PressureAssessmentRules.IsicPressureRow("A0111", "CLIMATE", "H3", new BigDecimal("0.600")),
                new PressureAssessmentRules.IsicPressureRow("A0111", "WATER", "M2", new BigDecimal("0.300")),
                new PressureAssessmentRules.IsicPressureRow("B0510", "CLIMATE", "L1", new BigDecimal("0.100")));
        // 준비(Given): 이번 업종에는 국제 업종(ISIC4) 코드가 "A0111" 하나만 연결돼 있다.
        var linkedIsic4Codes = List.of("A0111");

        // 실행(When): 업종의 압력을 계산한다.
        var result = PressureAssessmentRules.assess(linkedIsic4Codes, matrix);

        // 검증(Then): 국제 업종이 1개뿐이므로 A0111 의 대조표 값(수준·점수)이 그대로 나와야 한다.
        // B0510 행은 연결되지 않은 국제 업종이므로 결과에 없어야 한다.
        assertThat(result).containsExactlyInAnyOrder(
                new PressureAssessmentRules.PressureResult("CLIMATE", "H3", new BigDecimal("0.600")),
                new PressureAssessmentRules.PressureResult("WATER", "M2", new BigDecimal("0.300")));
    }

    @Test
    void 연결된_국제업종이_여러개이고_같은_압력코드가_겹치면_점수가_더_높은_쪽을_쓴다() {
        // 준비(Given): 대조표에는 A0111(기후,점수0.300)·B0510(기후,점수0.600)·A0111(수자원,점수0.300) 세 행이 있다.
        // CLIMATE 압력은 A0111 과 B0510 양쪽에 다 있어서 겹치지만, WATER 압력은 A0111 만 갖고 있다.
        var matrix = List.of(
                new PressureAssessmentRules.IsicPressureRow("A0111", "CLIMATE", "M2", new BigDecimal("0.300")),
                new PressureAssessmentRules.IsicPressureRow("B0510", "CLIMATE", "H3", new BigDecimal("0.600")),
                new PressureAssessmentRules.IsicPressureRow("A0111", "WATER", "M2", new BigDecimal("0.300")));
        // 준비(Given): 이번 업종에는 국제 업종(ISIC4) 코드가 "A0111"·"B0510" 두 개 연결돼 있다.
        var linkedIsic4Codes = List.of("A0111", "B0510");

        // 실행(When): 업종의 압력을 계산한다.
        var result = PressureAssessmentRules.assess(linkedIsic4Codes, matrix);

        // 검증(Then): CLIMATE 는 두 행 중 점수가 더 높은 B0510 쪽(H3, 0.600)이 결과가 돼야 한다(최댓값 합치기).
        // WATER 는 A0111 혼자만 있는 압력이라 그 값(M2, 0.300)을 그대로 써야 한다.
        assertThat(result).containsExactlyInAnyOrder(
                new PressureAssessmentRules.PressureResult("CLIMATE", "H3", new BigDecimal("0.600")),
                new PressureAssessmentRules.PressureResult("WATER", "M2", new BigDecimal("0.300")));
    }

    @Test
    void 같은_압력코드의_점수가_같으면_입력_순서와_무관하게_국제업종_사전순이_앞선_행을_쓴다() {
        // 준비(Given): A0111(기후, 점수0.200)과 B0510(기후, 점수0.200)은 점수가 똑같고 수준 라벨만 다르다.
        // A0111 이 B0510 보다 사전순(알파벳순)으로 앞선다.
        var rowA = new PressureAssessmentRules.IsicPressureRow("A0111", "CLIMATE", "L1", new BigDecimal("0.200"));
        var rowB = new PressureAssessmentRules.IsicPressureRow("B0510", "CLIMATE", "H3", new BigDecimal("0.200"));
        // 준비(Given): 이번 업종에는 국제 업종(ISIC4) 코드가 "A0111"·"B0510" 두 개 연결돼 있다.
        var linkedIsic4Codes = List.of("A0111", "B0510");
        // 준비(Given): matrix 리스트 순서만 바꾼 두 가지 경우를 만든다. A0111 을 먼저 넣은 경우와 B0510 을 먼저 넣은 경우다.
        var matrixWithAFirst = List.of(rowA, rowB);
        var matrixWithBFirst = List.of(rowB, rowA);

        // 실행(When): 두 matrix 순서 각각으로 업종의 압력을 계산한다.
        var resultWithAFirst = PressureAssessmentRules.assess(linkedIsic4Codes, matrixWithAFirst);
        var resultWithBFirst = PressureAssessmentRules.assess(linkedIsic4Codes, matrixWithBFirst);

        // 검증(Then): 점수가 같을 땐 사전순이 앞선 A0111 의 행(L1, 0.200)을 써야 한다.
        // matrix 리스트에 A0111 을 먼저 넣은 경우에도 결과가 L1 이어야 한다.
        assertThat(resultWithAFirst)
                .containsExactly(new PressureAssessmentRules.PressureResult("CLIMATE", "L1", new BigDecimal("0.200")));
        // 검증(Then): matrix 리스트에 B0510 을 먼저 넣어서 순서를 뒤집어도 결과는 똑같이 L1 이어야 한다(순서 의존 금지).
        assertThat(resultWithBFirst)
                .containsExactly(new PressureAssessmentRules.PressureResult("CLIMATE", "L1", new BigDecimal("0.200")));
    }

    @Test
    void 점수가_있는_행이_하나라도_있으면_점수가_없는_데이터없음_행을_밀어낸다() {
        // 준비(Given): A0111(기후, L1, 점수0.100)은 실제로 측정된 낮은 수준이고,
        // B0510(기후, ND, 점수null)은 "데이터 없음"이라 점수 자체가 없다.
        var rowWithScore = new PressureAssessmentRules.IsicPressureRow("A0111", "CLIMATE", "L1", new BigDecimal("0.100"));
        var rowNoData = new PressureAssessmentRules.IsicPressureRow("B0510", "CLIMATE", "ND", null);
        // 준비(Given): 이번 업종에는 국제 업종(ISIC4) 코드가 "A0111"·"B0510" 두 개 연결돼 있다.
        var linkedIsic4Codes = List.of("A0111", "B0510");
        // 준비(Given): 점수가 있는 행과 없는 행의 입력 순서를 둘 다 시험한다. 순서와 상관없이 같은 결과가 나와야 한다.
        var matrixWithScoreFirst = List.of(rowWithScore, rowNoData);
        var matrixWithNoDataFirst = List.of(rowNoData, rowWithScore);

        // 실행(When): 두 matrix 순서 각각으로 업종의 압력을 계산한다.
        var resultWithScoreFirst = PressureAssessmentRules.assess(linkedIsic4Codes, matrixWithScoreFirst);
        var resultWithNoDataFirst = PressureAssessmentRules.assess(linkedIsic4Codes, matrixWithNoDataFirst);

        // 검증(Then): 점수 크기가 아니라 "점수 있음"이 "데이터 없음(점수 없음)"보다 항상 이겨야 한다.
        // L1(점수0.100)이 ND 보다 수준이 낮아 보여도, ND 는 데이터가 없는 것이지 낮은 값이 아니므로 A0111 쪽이 남아야 한다.
        assertThat(resultWithScoreFirst)
                .containsExactly(new PressureAssessmentRules.PressureResult("CLIMATE", "L1", new BigDecimal("0.100")));
        // 검증(Then): matrix 순서를 뒤집어도(데이터 없음 행을 먼저 넣어도) 결과는 똑같이 점수가 있는 쪽이어야 한다.
        assertThat(resultWithNoDataFirst)
                .containsExactly(new PressureAssessmentRules.PressureResult("CLIMATE", "L1", new BigDecimal("0.100")));
    }

    @Test
    void 둘다_데이터없음이면_사전순으로_결정하고_결과도_데이터없음으로_유지한다() {
        // 준비(Given): A0111 과 B0510 둘 다 CLIMATE 압력에 대해 "데이터없음"(ND, 점수 null)이다.
        // 둘 다 점수가 없으므로 점수 비교로는 승자를 가릴 수 없고, 사전순으로만 가려야 한다.
        var rowA = new PressureAssessmentRules.IsicPressureRow("A0111", "CLIMATE", "ND", null);
        var rowB = new PressureAssessmentRules.IsicPressureRow("B0510", "CLIMATE", "ND", null);
        // 준비(Given): 이번 업종에는 국제 업종(ISIC4) 코드가 "A0111"·"B0510" 두 개 연결돼 있다.
        var linkedIsic4Codes = List.of("A0111", "B0510");
        // 준비(Given): matrix 리스트 순서만 바꾼 두 가지 경우를 만든다.
        var matrixWithAFirst = List.of(rowA, rowB);
        var matrixWithBFirst = List.of(rowB, rowA);

        // 실행(When): 두 matrix 순서 각각으로 업종의 압력을 계산한다.
        var resultWithAFirst = PressureAssessmentRules.assess(linkedIsic4Codes, matrixWithAFirst);
        var resultWithBFirst = PressureAssessmentRules.assess(linkedIsic4Codes, matrixWithBFirst);

        // 검증(Then): 사전순이 앞선 A0111 의 행이 남아야 하고, 그 결과도 여전히 "데이터없음"(ND, 점수 null)이어야 한다.
        // 점수가 없다고 해서 "낮음"으로 바뀌면 안 된다.
        assertThat(resultWithAFirst).containsExactly(new PressureAssessmentRules.PressureResult("CLIMATE", "ND", null));
        // 검증(Then): matrix 순서를 뒤집어도 결과는 똑같이 ND(점수 null)인 A0111 쪽이어야 한다(순서 의존 금지).
        assertThat(resultWithBFirst).containsExactly(new PressureAssessmentRules.PressureResult("CLIMATE", "ND", null));
    }

    @Test
    void 연관없음도_점수없음으로_다루고_점수있는_행에_밀린다() {
        // 준비(Given): A0111 은 CLIMATE 압력에 "연관없음"(NA, 점수 null)이고,
        // B0510 은 같은 CLIMATE 압력에 실제로 측정된 값(L2, 점수0.200)을 갖는다.
        var rowNotApplicable = new PressureAssessmentRules.IsicPressureRow("A0111", "CLIMATE", "NA", null);
        var rowWithScore = new PressureAssessmentRules.IsicPressureRow("B0510", "CLIMATE", "L2", new BigDecimal("0.200"));
        // 준비(Given): 이번 업종에는 국제 업종(ISIC4) 코드가 "A0111"·"B0510" 두 개 연결돼 있다.
        var linkedIsic4Codes = List.of("A0111", "B0510");

        // 실행(When): 업종의 압력을 계산한다.
        var result = PressureAssessmentRules.assess(linkedIsic4Codes, List.of(rowNotApplicable, rowWithScore));

        // 검증(Then): "연관없음"(NA)도 점수가 없는 것으로 다뤄져서, 점수가 있는 B0510(L2, 0.200) 쪽이 이겨야 한다.
        assertThat(result)
                .containsExactly(new PressureAssessmentRules.PressureResult("CLIMATE", "L2", new BigDecimal("0.200")));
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
        // (발전원 압력 점수는 pressure_level.score 를 조인해서 채우므로 정수에 가까운 값일 수 있지만,
        // PressureAssessmentRules 입장에선 다른 소수 점수와 똑같이 BigDecimal 로 다룬다)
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
