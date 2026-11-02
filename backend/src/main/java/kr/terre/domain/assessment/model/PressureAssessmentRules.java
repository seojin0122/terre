package kr.terre.domain.assessment.model;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 업종 → 압력(13개) 계산 규칙. 기존 업종-압력 대조표(ISIC4 기준)를 어떻게 업종의 압력으로
 * 바꾸는지를 다룬다. 지금은 "연결된 국제 업종(ISIC4)이 1개일 때는 대조표 값을 그대로 쓴다"와
 * "여러 개일 때 같은 압력 코드가 겹치면 점수가 더 높은 쪽을 쓴다"가 있다.
 * DB 조회(industry_pressure 테이블)는 infrastructure 에서 하고, 이 클래스는 이미 조회된 행만 받는다.
 */
public final class PressureAssessmentRules {
    private PressureAssessmentRules() {}

    /**
     * 대조표 한 행: 국제 업종(ISIC4) 코드 하나가 압력 코드 하나에 대해 갖는 수준·점수.
     * score 는 DB industry_pressure.score(NUMERIC(4,3))를 그대로 담는다(소수, 예: 0.800). 데이터없음·연관없음이면 null.
     */
    public record IsicPressureRow(String isic4Code, String pressureCode, String level, BigDecimal score) {}

    /** 업종 하나의 압력 계산 결과: 압력 코드별 수준·점수. score 는 API 응답에 안 나가고 내부 비교에만 쓴다. */
    public record PressureResult(String pressureCode, String level, BigDecimal score) {}

    /**
     * 발전원(에너지원) 압력 대조표 한 행: 발전원 코드 하나가 압력 코드 하나에 대해 갖는 수준·점수.
     * DB energy_source_pressure 표엔 점수 칼럼이 없어서, score 는 level 로 pressure_level.score 를 조인해서 채운다.
     */
    public record EnergySourceRow(String energySourceCode, String pressureCode, String level, BigDecimal score) {}

    /**
     * 업종에 연결된 국제 업종(ISIC4) 코드 목록과 대조표 행을 받아 업종의 압력 결과를 계산한다.
     * 연결된 국제 업종이 1개면 대조표에서 그 코드의 행을 그대로 결과로 쓴다.
     * 연결된 국제 업종이 여러 개여서 같은 압력 코드가 겹치면, 점수가 더 높은 행만 남긴다.
     * 점수까지 같으면 국제 업종(ISIC4) 코드가 사전순으로 더 앞선 행을 남긴다(입력 순서와 무관하게 결과가 항상 같아야 한다).
     *
     * @param linkedIsic4Codes 업종에 연결된 국제 업종(ISIC4) 코드 목록. 예: ["A0111", "B0510"]
     * @param matrix           업종-압력 대조표 전체 행(여러 국제 업종·압력이 섞여 있어도 됨). 이 중
     *                         linkedIsic4Codes 와 일치하는 행만 계산에 쓰인다.
     * @return 압력 코드별로 하나씩만 남은 계산 결과
     */
    public static List<PressureResult> assess(List<String> linkedIsic4Codes, List<IsicPressureRow> matrix) {
        // 1) 압력 코드(pressureCode)별로 지금까지 본 것 중 가장 우선순위가 높은 "원본 행"을 담아 둘 상자를 만든다.
        // 결과(PressureResult)가 아니라 원본 행(IsicPressureRow)을 담는 이유는, 점수가 같을 때 비교할 isic4Code 값이
        // 필요하기 때문이다. 예: CLIMATE -> IsicPressureRow("A0111", "CLIMATE", "L1", 20).
        // LinkedHashMap 을 써서 먼저 나온 압력 코드 순서가 유지되게 한다.
        Map<String, IsicPressureRow> bestRowByPressureCode = new LinkedHashMap<>();

        // 2) 대조표(matrix) 행을 하나씩 살펴본다.
        for (IsicPressureRow row : matrix) {
            // 3) 행의 isic4Code 가 이번 업종에 연결된 국제 업종 코드 목록에 없으면 건너뛴다.
            // 예: linkedIsic4Codes = ["A0111"] 인데 row.isic4Code() 가 "B0510" 이면 걸러진다.
            if (!linkedIsic4Codes.contains(row.isic4Code())) {
                continue;
            }

            // 4) 같은 압력 코드로 이미 담아 둔 행이 있는지 찾는다. 없으면 null 이 돌아온다.
            IsicPressureRow existing = bestRowByPressureCode.get(row.pressureCode());

            // 5) 이번 행을 남길지 결정한다.
            // - 아직 이 압력 코드로 담긴 게 없으면 무조건 남긴다.
            // - 기존 행은 점수가 없는데(null, 데이터없음) 이번 행은 점수가 있으면 남긴다.
            //   점수가 있는 쪽이 "데이터없음"보다 항상 이겨야 한다(낮은 점수라도 측정된 값이 더 정확하다).
            // - 기존 행은 점수가 있는데 이번 행은 점수가 없으면 남기지 않는다(기존 그대로 유지).
            // - 그 외(둘 다 점수가 있고 같거나, 둘 다 점수가 없음)는 "동점"으로 본다. 동점이면 점수가
            //   더 높은 쪽이 아니라 isic4Code 가 사전순으로 더 앞선 쪽을 남긴다. 예: existing 이
            //   "B0510", row 가 "A0111" 이면 row 로 바뀐다. 둘 다 점수가 null 이어도 이 규칙을 그대로
            //   적용해서, 입력 순서와 무관하게 항상 같은 승자가 나오게 한다(결과 점수는 null 로 유지됨).
            boolean shouldReplace;
            if (existing == null) {
                shouldReplace = true;
            } else if (existing.score() == null && row.score() != null) {
                shouldReplace = true;
            } else if (existing.score() != null && row.score() == null) {
                shouldReplace = false;
            } else {
                // 여기 오면 둘 다 점수가 있고 같은 값이거나, 둘 다 점수가 없는(null) 경우다.
                // BigDecimal 은 스케일(소수 자릿수)이 달라도 값이 같으면 동점으로 봐야 하므로 compareTo 를 쓴다
                // (equals 는 "0.80"과 "0.800"을 다르다고 본다).
                boolean isTie = row.score() == null || row.score().compareTo(existing.score()) == 0;
                if (isTie) {
                    shouldReplace = row.isic4Code().compareTo(existing.isic4Code()) < 0;
                } else {
                    shouldReplace = row.score().compareTo(existing.score()) > 0;
                }
            }
            if (shouldReplace) {
                bestRowByPressureCode.put(row.pressureCode(), row);
            }
        }

        // 6) 압력 코드별로 하나씩만 남은 원본 행들을 PressureResult 로 바꿔 리스트로 모아서 돌려준다.
        return bestRowByPressureCode.values().stream()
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
        // 예: energySourceCode = "COAL" 이면 COAL 행만 골라져서 "CLIMATE" -> EnergySourceRow("COAL","CLIMATE","H4",80) 가 담긴다.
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
