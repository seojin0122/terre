package kr.terre.domain.assessment.model;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 업종 → 압력(13개) 계산 규칙. 기존 업종-압력 대조표(ISIC4 기준)를 어떻게 업종의 압력으로
 * 바꾸는지를 다룬다. 지금은 "연결된 국제 업종(ISIC4)이 1개일 때는 대조표 값을 그대로 쓴다"만 있다.
 * DB 조회(industry_pressure 테이블)는 infrastructure 에서 하고, 이 클래스는 이미 조회된 행만 받는다.
 */
public final class PressureAssessmentRules {
    private PressureAssessmentRules() {}

    /** 대조표 한 행: 국제 업종(ISIC4) 코드 하나가 압력 코드 하나에 대해 갖는 수준·점수. */
    public record IsicPressureRow(String isic4Code, String pressureCode, String level, Integer score) {}

    /** 업종 하나의 압력 계산 결과: 압력 코드별 수준·점수. */
    public record PressureResult(String pressureCode, String level, Integer score) {}

    /**
     * 업종에 연결된 국제 업종(ISIC4) 코드 목록과 대조표 행을 받아 업종의 압력 결과를 계산한다.
     * 연결된 국제 업종이 1개면 대조표에서 그 코드의 행을 그대로 결과로 쓴다.
     */
    public static List<PressureResult> assess(List<String> linkedIsic4Codes, List<IsicPressureRow> matrix) {
        // 1) 대조표(matrix) 중에서 이번 업종에 연결된 국제 업종(ISIC4) 코드와 일치하는 행만 남긴다.
        // 예: linkedIsic4Codes = ["A0111"] 이면 B0510 행은 걸러진다.
        return matrix.stream()
                // 2) 행의 isic4Code 가 연결된 코드 목록에 들어있는지 확인한다.
                .filter(row -> linkedIsic4Codes.contains(row.isic4Code()))
                // 3) 남은 행을 압력 코드·수준·점수만 담은 PressureResult 로 그대로 바꾼다.
                .map(row -> new PressureResult(row.pressureCode(), row.level(), row.score()))
                // 4) 리스트로 모아서 돌려준다.
                .collect(Collectors.toList());
    }
}
