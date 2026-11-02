package kr.terre.domain.assessment.model;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 업종 → 압력(13개) 계산 규칙. 업종-압력 대조표(industry_pressure, 대조표 1) 행을 압력 계산 결과로 바꾼다.
 *
 * <p>대조표의 기본키는 (대조표 버전, 업종 코드(KSIC), 압력 코드)라서, 한 업종·한 압력에는 행이 딱 하나뿐이다.
 * 업종에 국제 업종(ISIC4)이나 ENCORE 기준 활동이 여러 개 걸려도, "복수 활동 중 최댓값" 합치기는 대조표
 * 적용 때(S15P31C107-80) 이미 끝나 있다. 그래서 여기서는 대조표 값을 그대로 옮기기만 한다.
 */
public final class PressureAssessmentRules {
    private PressureAssessmentRules() {}

    /**
     * 대조표 한 행: 업종(KSIC) 하나가 압력 코드 하나에 대해 갖는 수준·점수. 호출하는 쪽이 이미 업종 코드로
     * 걸러서 넘기므로(한 업종의 한 압력에는 행이 하나뿐이라) 여기서는 업종 코드를 따로 담지 않는다.
     */
    public record IndustryPressureRow(String pressureCode, String level, BigDecimal score) {}

    /** 업종 하나의 압력 계산 결과: 압력 코드별 수준·점수. score 는 대조표 원본 값을 그대로 담아 둘 뿐, API 응답에는 안 나간다. */
    public record PressureResult(String pressureCode, String level, BigDecimal score) {}

    /**
     * 발전원(에너지원) 압력 대조표 한 행: 발전원 코드 하나가 압력 코드 하나에 대해 갖는 수준·점수.
     * DB energy_source_pressure 표엔 점수 칼럼이 없어서, score 는 level 로 pressure_level.score 를 조인해서 채운다.
     */
    public record EnergySourceRow(String energySourceCode, String pressureCode, String level, BigDecimal score) {}

    /**
     * 업종-압력 대조표 행을 압력 계산 결과로 바꾼다. 업종 하나의 압력 하나당 대조표에 행이 딱 하나뿐이므로
     * 합치거나 비교할 것 없이 그대로 옮긴다.
     *
     * @param matrix 조회해 온 업종-압력 대조표 행(이미 업종 코드로 걸러진 것)
     * @return 압력 코드별 계산 결과
     */
    public static List<PressureResult> assess(List<IndustryPressureRow> matrix) {
        return matrix.stream()
                .map(row -> new PressureResult(row.pressureCode(), row.level(), row.score()))
                .toList();
    }

    /**
     * 업종 압력 계산 결과(baseResults)에 사업장이 고른 발전원(energySourceCode)의 압력 대조표(energyMatrix)를
     * 덮어씌운다. energyMatrix 에 energySourceCode 와 일치하는 행이 있으면 그 행의 pressureCode 에 해당하는
     * 결과를 발전원 값(level·score)으로 완전히 교체한다(업종 계산값은 버린다). 일치하는 발전원 행이 없는
     * 압력 코드는 baseResults 그대로 둔다. energySourceCode 가 null 이면(발전원 선택 안 함) baseResults 를
     * 그대로 돌려준다.
     *
     * @param baseResults      {@link #assess} 로 구한 업종 기준 압력 계산 결과
     * @param energySourceCode 사업장이 고른 발전원 코드. 안 골랐으면 null
     * @param energyMatrix     발전원-압력 대조표 전체 행(여러 발전원이 섞여 있어도 됨). 이 중
     *                         energySourceCode 와 일치하는 행만 덮어쓰기에 쓰인다.
     * @return 발전원 값으로 덮어쓴(또는 energySourceCode 가 null 이면 그대로인) 최종 압력 결과
     */
    public static List<PressureResult> applyEnergySourceOverride(
            List<PressureResult> baseResults, String energySourceCode, List<EnergySourceRow> energyMatrix) {
        // 1) 발전원을 고르지 않았으면(energySourceCode == null) 덮어쓸 게 없으므로 baseResults 를 그대로 돌려준다.
        if (energySourceCode == null) {
            return baseResults;
        }

        // 2) 발전원 대조표(energyMatrix)에서 선택된 발전원 코드와 같은 행만 골라
        // 압력 코드(pressureCode) -> 그 행으로 매핑해 둔다.
        // 예: energySourceCode = "COAL" 이면 COAL 행만 골라져서 "CLIMATE" -> EnergySourceRow("COAL","CLIMATE","H4",0.800) 가 담긴다.
        Map<String, EnergySourceRow> overrideRowByPressureCode = new LinkedHashMap<>();
        for (EnergySourceRow row : energyMatrix) {
            if (row.energySourceCode().equals(energySourceCode)) {
                overrideRowByPressureCode.put(row.pressureCode(), row);
            }
        }

        // 3) baseResults 를 압력 코드 기준으로 하나씩 보면서, 같은 압력 코드로 덮어쓸 발전원 행이 있으면
        // 그 행의 level·score 로 완전히 교체한 새 PressureResult 를 만들고, 없으면 기존 값을 그대로 쓴다.
        return baseResults.stream()
                .map(base -> {
                    // overrideRow 는 없으면(일치하는 발전원 행이 없으면) null 이 된다.
                    EnergySourceRow overrideRow = overrideRowByPressureCode.get(base.pressureCode());
                    if (overrideRow == null) {
                        return base;
                    }
                    return new PressureResult(base.pressureCode(), overrideRow.level(), overrideRow.score());
                })
                .toList();
    }
}
