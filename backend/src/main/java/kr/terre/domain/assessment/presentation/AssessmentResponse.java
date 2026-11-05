package kr.terre.domain.assessment.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kr.terre.domain.assessment.application.AssessmentService.AssessmentView;
import kr.terre.domain.setting.application.IssueAccessService;

/**
 * GET /api/v1/sites/{id}/assessments/latest · POST /api/v1/sites/{id}/assessments 의 응답.
 * frontend/src/lib/api.ts 의 Assessment 와 이름·모양을 맞춘다.
 */
public record AssessmentResponse(long id, OffsetDateTime createdAt, boolean stale, String staleReason,
        SiteView site, InputView input, SummaryView summary, List<PressureView> pressures, List<IssueView> issues,
        Integer issueLimit, List<TableVersionView> tableVersions, boolean actionSnapshotAvailable, SpatialView spatial) {

    /** 사업장 헤더(번호·소속 기업·이름). 소유권이 확인된 지금 값이다(과거 진단 결과와 별개). */
    public record SiteView(long id, long orgId, String name) {}

    /** 진단할 때 쓴 사업 활동 정보. */
    public record InputView(String industryCode, String industryName, String processText, String scaleText,
            String materialText) {}

    /** 업종 요약(ISIC4/ENCORE 근거·ISIC5 연결 포함). */
    public record IndustryView(String code, String name, String isicCodes, boolean multiIsic,
            boolean multiActivity, String energySource, Object industryMapping) {}

    public record SummaryView(IndustryView industry, Map<String, Integer> groupCounts, String locationLevel,
            Integer coreRadiusM, Boolean protectedLayerAvailable, List<String> locationReasons,
            Boolean insideSensitive, Integer protectedWithinCore, Integer speciesWithinCore,
            Integer endangeredWithinCore, Integer endangeredVerified) {}

    /** 진단 당시 저장된 위치 판단만 공개한다. 관측 좌표나 현재 주변 조회값은 포함하지 않는다. */
    public record SpatialView(Double nearestSensitiveAreaM, List<NearProtectedArea> nearest) {}
    public record NearProtectedArea(String kind, String kindName, String name, Double distanceM, Boolean inside) {}

    /** 압력 하나(결과 스냅샷 값 그대로, driver 도 저장 때 고정한 값이다). */
    public record PressureView(String code, String name, String driver, String level, String levelLabel,
            String source) {}

    /**
     * 이슈 하나. locked=true 면 무료 열람 제한에 막힌 이슈라, 서버가 순위·그룹·잠금표시만 내려 보내고
     * 코드·이름·압력수준·위치유무·근거는 값 자체를 비워(null) 응답 본문에서 뺀다(화면 잠금만으로는 우회 열람이 된다).
     * 프런트 표시 어댑터(diagnosisIssues.ts)가 읽는 잠금 필드 이름이 locked 다.
     *
     * <p>locked=false 라도 근거(evidence)는 전환벽에 막힌 기업(limited=true)이면 null 이다 — 무료 할당
     * 안에 든 이슈도 "미리보기"일 뿐이라 이름·그룹·압력수준까지만 보여주고 근거는 유료 상세로 본다.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record IssueView(int rank, String code, String name, String group, String pressureLevel,
            Boolean noLocation, List<String> evidence, boolean locked) {

        /**
         * 열린 이슈: 미리보기(코드·이름·그룹·압력수준·위치유무)를 담는다. evidence 는 전환벽에 막히지 않은
         * 조회(ADMIN/CONSULTANT/PRO·전환벽 꺼진 전체무료)에서만 채워 넘긴다(limited=true 면 호출하는 쪽이 null 을 넘긴다).
         */
        static IssueView opened(int rank, String code, String name, String group, String pressureLevel,
                boolean noLocation, List<String> evidence) {
            return new IssueView(rank, code, name, group, pressureLevel, noLocation, evidence, false);
        }

        /** 잠긴 이슈: 순위·그룹만 남기고 상세(근거 포함)는 담지 않는다(null 이라 JSON 에서 빠진다). */
        static IssueView lockedRow(int rank, String group) {
            return new IssueView(rank, null, null, group, null, null, null, true);
        }
    }

    public record TableVersionView(String label) {}

    /**
     * 진단 조회·저장 결과(view)를, 이슈 열람 제한(selection)을 반영한 응답으로 바꾼다.
     *
     * <p>압력 동인(driver)과 대조표 버전 표시(tableVersions)는 저장 때 결과 스냅샷에 고정한 값만 쓴다 — 지금
     * 기준정보·활성 버전을 다시 읽어 붙이면, 관리자가 다른 버전을 활성화한 뒤 과거 진단에 지금 라벨이 섞인다.
     * 고정값이 없는 예전 진단은 지금 값으로 소급해 채우지 않고 비워 둔다(driver=null, tableVersions=[]).
     *
     * @param selection 이번 조회자에게 지금 열어 줄 이슈 번호 목록(무료/유료 제한 반영, setting 도메인 공개 경계)
     */
    public static AssessmentResponse from(AssessmentView view, IssueAccessService.Selection selection) {
        Map<String, Object> snapshot = view.resultSnapshot() == null ? Map.of() : view.resultSnapshot();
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
                (List<Map<String, Object>>) snapshot.getOrDefault("pressures", List.of());
        List<PressureView> pressures = pressureRows.stream().map(row -> new PressureView(
                string(row, "code"), string(row, "name"), string(row, "driver"),
                string(row, "level"), string(row, "levelLabel"), string(row, "source"))).toList();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> issueRows =
                (List<Map<String, Object>>) snapshot.getOrDefault("issues", List.of());
        List<String> openIssueIds = selection.openIssueIds();
        // limited=true 면 무료 전환벽에 막힌 기업이다 — 무료 할당 안에 든(openIssueIds) 이슈도 "미리보기"일
        // 뿐이라 근거(evidence)까지는 보여주지 않는다. ADMIN/CONSULTANT/PRO·전환벽이 꺼진 전체무료만 근거를 본다.
        boolean limited = selection.context().limited();
        List<IssueView> issues = new ArrayList<>();
        for (int i = 0; i < issueRows.size(); i++) {
            Map<String, Object> row = issueRows.get(i);
            String code = string(row, "code");
            // 순위는 저장된 순서(1부터)다 — issueAccessRows 가 열람 제한에 넘긴 순위와 같다.
            int rank = i + 1;
            // 열람 제한(selection)이 연 이슈만 상세를 담고, 나머지는 순위·그룹만 담아 상세를 응답에서 뺀다.
            issues.add(openIssueIds.contains(code)
                    ? IssueView.opened(rank, code, string(row, "name"), string(row, "group"),
                            string(row, "pressureLevel"), bool(row, "noLocation"), limited ? null : evidence(row))
                    : IssueView.lockedRow(rank, string(row, "group")));
        }
        Integer issueLimit = selection.context().limited() ? selection.context().freeIssueLimit() : null;

        // 저장 때 고정한 대조표 버전 표시값(라벨)만 옮긴다. 없으면(예전 진단) 빈 목록이다.
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> versionRows =
                (List<Map<String, Object>>) snapshot.getOrDefault("tableVersions", List.of());
        List<TableVersionView> tableVersions = versionRows.stream()
                .map(v -> new TableVersionView(string(v, "label"))).toList();

        SiteView siteView = new SiteView(view.site().id(), view.site().orgId(), view.site().name());

        Map<String, Object> spatial = view.spatial() == null ? Map.of() : view.spatial();
        SummaryView summaryView = new SummaryView(industryView, groupCounts(snapshot),
                firstString(summary, spatial, "locationLevel"),
                firstInteger(summary, spatial, "coreRadiusM"),
                firstBoolean(summary, spatial, "protectedLayerAvailable"), firstStrings(summary, spatial, "locationReasons"),
                firstBoolean(summary, spatial, "insideSensitive"), firstInteger(summary, spatial, "protectedWithinCore"),
                firstInteger(summary, spatial, "speciesWithinCore"), firstInteger(summary, spatial, "endangeredWithinCore"),
                firstInteger(summary, spatial, "endangeredVerified"));
        Object nearest = spatial.get("nearestSensitiveAreaM");
        return new AssessmentResponse(view.id(), view.createdAt(), view.stale(), view.staleReason(), siteView,
                inputView, summaryView, pressures, issues, issueLimit, tableVersions,
                snapshot.get("recommendations") instanceof List<?>,
                new SpatialView(nearest instanceof Number n ? n.doubleValue() : null, nearestAreas(spatial.get("nearest"))));
    }

    /** 이슈 열람 제한에 쓸 Issue 목록(코드·순위·그룹)을 결과 스냅샷에서 뽑는다. rank 는 저장된 순서(1부터)다. */
    public static List<IssueAccessService.Issue> issueAccessRows(AssessmentView view) {
        Map<String, Object> snapshot = view.resultSnapshot() == null ? Map.of() : view.resultSnapshot();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> issueRows =
                (List<Map<String, Object>>) snapshot.getOrDefault("issues", List.of());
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

    private static Map<String, Integer> groupCounts(Map<String, Object> snapshot) {
        if (!(snapshot.get("issues") instanceof List<?> rows)) return null;
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        List.of("FIRST", "CHECK", "REFERENCE", "INCALCULABLE").forEach(key -> counts.put(key, 0));
        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> row) || !(row.get("group") instanceof String group)) return null;
            if (counts.containsKey(group)) counts.put(group, counts.get(group) + 1);
            else if (!"NOT_RELEVANT".equals(group)) return null;
        }
        return counts;
    }

    private static Integer integer(Object value) { return value instanceof Number n ? n.intValue() : null; }
    private static Boolean booleanValue(Object value) { return value instanceof Boolean b ? b : null; }
    private static String firstString(Map<String, Object> first, Map<String, Object> second, String key) {
        String value = string(first, key); return value != null ? value : string(second, key);
    }
    private static Integer firstInteger(Map<String, Object> a, Map<String, Object> b, String key) {
        Integer value = integer(a.get(key)); if (value != null) return value;
        return integer(b.get(key));
    }
    private static Boolean firstBoolean(Map<String, Object> a, Map<String, Object> b, String key) {
        Boolean value = booleanValue(a.get(key)); return value != null ? value : booleanValue(b.get(key));
    }
    private static List<String> strings(Object value) {
        return value instanceof List<?> list ? list.stream().filter(String.class::isInstance).map(String.class::cast).toList() : List.of();
    }
    private static List<String> firstStrings(Map<String, Object> first, Map<String, Object> second, String key) {
        return strings(first.get(key) instanceof List<?> ? first.get(key) : second.get(key));
    }
    private static List<NearProtectedArea> nearestAreas(Object value) {
        if (!(value instanceof List<?> rows)) return null;
        List<NearProtectedArea> result = new ArrayList<>();
        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> raw)) continue;
            Object name = raw.get("name"), distance = raw.get("distanceM");
            if (!(name instanceof String) || !(distance instanceof Number n)) continue;
            result.add(new NearProtectedArea(raw.get("kind") instanceof String kind ? kind : null,
                    raw.get("kindName") instanceof String kindName ? kindName : null, (String) name,
                    n.doubleValue(), booleanValue(raw.get("inside"))));
        }
        return result;
    }

    /** 이슈 행에 저장된 근거 문자열 목록을 읽는다. 예전 진단(저장 때 evidence 를 안 남겼던 자료)은 빈 목록이다. */
    @SuppressWarnings("unchecked")
    private static List<String> evidence(Map<String, Object> row) {
        Object value = row.get("evidence");
        return value instanceof List<?> list ? (List<String>) list : List.of();
    }
}
