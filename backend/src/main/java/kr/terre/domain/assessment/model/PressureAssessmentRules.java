package kr.terre.domain.assessment.model;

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

    /** 대조표 한 행: 국제 업종(ISIC4) 코드 하나가 압력 코드 하나에 대해 갖는 수준·점수. */
    public record IsicPressureRow(String isic4Code, String pressureCode, String level, Integer score) {}

    /** 업종 하나의 압력 계산 결과: 압력 코드별 수준·점수. */
    public record PressureResult(String pressureCode, String level, Integer score) {}

    /**
     * 업종에 연결된 국제 업종(ISIC4) 코드 목록과 대조표 행을 받아 업종의 압력 결과를 계산한다.
     * 연결된 국제 업종이 1개면 대조표에서 그 코드의 행을 그대로 결과로 쓴다.
     * 연결된 국제 업종이 여러 개여서 같은 압력 코드가 겹치면, 점수가 더 높은 행만 남긴다.
     * 점수까지 같으면 국제 업종(ISIC4) 코드가 사전순으로 더 앞선 행을 남긴다(입력 순서와 무관하게 결과가 항상 같아야 한다).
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
            // - 둘 다 점수가 있으면: 점수가 기존보다 더 높으면 남긴다. 점수가 같으면 isic4Code 가
            //   사전순으로 더 앞선 쪽을 남긴다. 예: existing 이 "B0510", row 가 "A0111" 이면 row 로 바뀐다.
            // - 둘 다 점수가 없으면(둘 다 데이터없음): 이번 범위 밖이므로 NPE 만 나지 않게 기존 행을 그대로 둔다.
            boolean shouldReplace;
            if (existing == null) {
                shouldReplace = true;
            } else if (existing.score() == null && row.score() != null) {
                shouldReplace = true;
            } else if (existing.score() != null && row.score() == null) {
                shouldReplace = false;
            } else if (existing.score() == null && row.score() == null) {
                shouldReplace = false;
            } else {
                shouldReplace = row.score() > existing.score()
                        || (row.score().equals(existing.score())
                                && row.isic4Code().compareTo(existing.isic4Code()) < 0);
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
}
