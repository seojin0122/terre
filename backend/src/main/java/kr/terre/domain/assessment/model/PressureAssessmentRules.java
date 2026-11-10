package kr.terre.domain.assessment.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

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
     * 압력 기준 13개 전체(pressureCodesInOrder)를 기준으로 압력 계산 결과를 만든다. 사업장이 발전원을
     * 골랐고(energySourceCode != null) 그 발전원의 대조표 행이 하나라도 있으면 발전원-압력 대조표
     * (energyMatrix)를 통째로 쓴다. 발전원을 안 골랐거나, 골랐어도 그 대조표 자료가 아예 없으면(행 0개)
     * 업종-압력 대조표(industryMatrix)를 통째로 쓴다 — 둘을 섞지 않는다. 고른 대조표에 없는 압력 코드는
     * 데이터없음(ND, 점수 null)으로 채운다(압력 기준 자체가 사라지면 안 된다).
     *
     * @param pressureCodesInOrder 압력 기준 코드 전체(정렬된 순서, 보통 13개)
     * @param industryMatrix       조회해 온 업종-압력 대조표 행(이미 업종 코드로 걸러진 것)
     * @param energySourceCode     사업장이 고른 발전원 코드. 안 골랐으면 null
     * @param energyMatrix         조회해 온 발전원-압력 대조표 행(이미 발전원 코드로 걸러진 것)
     * @return pressureCodesInOrder 순서 그대로인 압력 코드별 계산 결과
     */
    public static List<PressureResult> assess(List<String> pressureCodesInOrder,
            List<IndustryPressureRow> industryMatrix, String energySourceCode, List<EnergySourceRow> energyMatrix) {
        // 1) 발전원을 골랐고(energySourceCode != null) 그 발전원의 대조표 행이 하나라도 있으면 발전원 맵을 쓴다.
        // 발전원을 안 골랐거나, 골랐어도 대조표 자료가 아예 없으면(행 0개) 업종 맵으로 돌아간다.
        // 압력 코드 -> 그 압력의 level·score 로 미리 꺼내 둔다(둘을 섞지 않는다).
        Map<String, LevelScore> chosen = usesEnergySource(energySourceCode, energyMatrix)
                ? energyMatrix.stream().collect(Collectors.toMap(EnergySourceRow::pressureCode,
                        row -> new LevelScore(row.level(), row.score())))
                : industryMatrix.stream().collect(Collectors.toMap(IndustryPressureRow::pressureCode,
                        row -> new LevelScore(row.level(), row.score())));

        // 2) 압력 기준 코드 전체(pressureCodesInOrder)를 순서대로 돌면서, 고른 맵에 값이 있으면 그 값을,
        // 없으면 데이터없음(ND, 점수 null)을 결과로 채운다 — 압력 기준 자체가 사라지지 않는다.
        return pressureCodesInOrder.stream()
                .map(code -> {
                    LevelScore found = chosen.get(code);
                    return found != null ? new PressureResult(code, found.level(), found.score())
                            : new PressureResult(code, "ND", null);
                })
                .toList();
    }

    /**
     * {@link #assess} 가 발전원 맵을 쓰는지 판정한다. 발전원을 골랐고 그 발전원의 대조표 행이 하나라도 있어야 한다.
     * 결과에 "어느 맵에서 나왔는지"를 적는 쪽도 이 판정을 그대로 써야 한다 — 따로 적으면 계산과 표시가 어긋난다.
     *
     * @param energySourceCode 사업장이 고른 발전원 코드. 안 골랐으면 null
     * @param energyMatrix     조회해 온 발전원-압력 대조표 행(이미 발전원 코드로 걸러진 것)
     * @return 발전원 맵을 쓰면 true, 업종 맵을 쓰면 false
     */
    public static boolean usesEnergySource(String energySourceCode, List<EnergySourceRow> energyMatrix) {
        return energySourceCode != null && !energyMatrix.isEmpty();
    }

    private record LevelScore(String level, BigDecimal score) {}
}
