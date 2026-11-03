package kr.terre.domain.assessment.presentation;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kr.terre.domain.assessment.application.AssessmentService.AssessmentView;
import kr.terre.domain.reference.model.ActiveTableVersion;
import kr.terre.domain.setting.application.IssueAccessService;

/**
 * GET /api/v1/sites/{id}/assessments/latest · POST /api/v1/sites/{id}/assessments 의 응답.
 * frontend/src/lib/api.ts 의 Assessment 와 이름·모양을 맞춘다.
 */
public record AssessmentResponse(long id, OffsetDateTime createdAt, boolean stale, String staleReason,
        InputView input, SummaryView summary, List<PressureView> pressures, List<IssueView> issues,
        Integer issueLimit, List<TableVersionView> tableVersions) {

    /** 진단할 때 쓴 사업 활동 정보. */
    public record InputView(String industryCode, String industryName, String processText, String scaleText,
            String materialText) {}

    /** 업종 요약(ISIC4/ENCORE 근거·ISIC5 연결 포함). */
    public record IndustryView(String code, String name, String isicCodes, boolean multiIsic,
            boolean multiActivity, String energySource, Object industryMapping) {}

    public record SummaryView(IndustryView industry) {}

    /** 압력 하나(결과 스냅샷 값 그대로, driver 는 압력 종류 기준정보에서 다시 찾는다). */
    public record PressureView(String code, String name, String driver, String level, String levelLabel,
            String source) {}

    /** 이슈 하나. open=false 면 유료 전환벽에 막혀 상세(압력수준·근거)를 안 보여줘야 하는 이슈다. */
    public record IssueView(String code, String name, String group, String pressureLevel, boolean noLocation,
            boolean open) {}

    public record TableVersionView(String label) {}

    /**
     * 진단 조회·저장 결과(view)를, 이슈 열람 제한(selection)·압력 기준정보(driverByCode)·대조표 버전
     * 표시(activeVersions)를 반영한 응답으로 바꾼다.
     *
     * <p>대조표 버전 표시는 진단 당시 쓴 버전이 아니라 지금 활성인 버전 목록이다 — 저장된 스냅샷은 종류별
     * 버전 번호(id)만 담고 있어 라벨을 바로 복원할 수 없고, 번호로 과거 버전을 다시 찾는 조회는 아직 없다.
     *
     * @param selection 이번 조회자에게 지금 열어 줄 이슈 번호 목록(무료/유료 제한 반영, setting 도메인 공개 경계)
     */
    public static AssessmentResponse from(AssessmentView view, IssueAccessService.Selection selection,
            Map<String, String> driverByCode, List<ActiveTableVersion> activeVersions) {
        Map<String, Object> input = view.input();
        Map<String, Object> summary = view.summary();
        @SuppressWarnings("unchecked")
        Map<String, Object> industry = (Map<String, Object>) summary.getOrDefault("industry", Map.of());

        InputView inputView = new InputView(string(input, "industryCode"), string(industry, "name"),
                string(input, "processText"), string(input, "scaleText"), string(input, "materialText"));
        IndustryView industryView = new IndustryView(string(industry, "code"), string(industry, "name"),
                string(industry, "isicCodes"), bool(industry, "multiIsic"), bool(industry, "multiActivity"),
                string(industry, "energySource"), industry.get("industryMapping"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> pressureRows =
                (List<Map<String, Object>>) view.resultSnapshot().getOrDefault("pressures", List.of());
        List<PressureView> pressures = pressureRows.stream().map(row -> new PressureView(
                string(row, "code"), string(row, "name"), driverByCode.get(row.get("code")),
                string(row, "level"), string(row, "levelLabel"), string(row, "source"))).toList();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> issueRows =
                (List<Map<String, Object>>) view.resultSnapshot().getOrDefault("issues", List.of());
        List<String> openIssueIds = selection.openIssueIds();
        List<IssueView> issues = new ArrayList<>();
        for (Map<String, Object> row : issueRows) {
            String code = string(row, "code");
            issues.add(new IssueView(code, string(row, "name"), string(row, "group"),
                    string(row, "pressureLevel"), bool(row, "noLocation"), openIssueIds.contains(code)));
        }
        Integer issueLimit = selection.context().limited() ? selection.context().freeIssueLimit() : null;

        List<TableVersionView> tableVersions = activeVersions.stream()
                .map(v -> new TableVersionView(v.label())).toList();

        return new AssessmentResponse(view.id(), view.createdAt(), view.stale(), view.staleReason(), inputView,
                new SummaryView(industryView), pressures, issues, issueLimit, tableVersions);
    }

    /** 이슈 열람 제한에 쓸 Issue 목록(코드·순위·그룹)을 결과 스냅샷에서 뽑는다. rank 는 저장된 순서(1부터)다. */
    public static List<IssueAccessService.Issue> issueAccessRows(AssessmentView view) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> issueRows =
                (List<Map<String, Object>>) view.resultSnapshot().getOrDefault("issues", List.of());
        List<IssueAccessService.Issue> rows = new ArrayList<>();
        for (int i = 0; i < issueRows.size(); i++) {
            Map<String, Object> row = issueRows.get(i);
            rows.add(new IssueAccessService.Issue(string(row, "code"), i + 1, string(row, "group")));
        }
        return rows;
    }

    private static String string(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : value.toString();
    }

    private static boolean bool(Map<String, Object> map, String key) {
        return Boolean.TRUE.equals(map.get(key));
    }
}
