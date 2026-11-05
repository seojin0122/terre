package kr.terre.domain.assessment.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.assessment.application.AssessmentService.AssessmentView;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.domain.site.application.SiteAccess;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class AssessmentResponseTest {

    @Test
    void 위치와_그룹_요약은_저장된_값만_선별하고_관측좌표를_노출하지_않는다() throws Exception {
        var saved = view(Map.of(), Map.of(), List.of(), List.of(
                row("code", "FIRST1", "name", "확인1", "group", "FIRST"),
                row("code", "NONE", "name", "해당없음", "group", "NOT_RELEVANT")));
        var spatial = row("locationLevel", "HIGH", "coreRadiusM", 5000,
                "protectedLayerAvailable", true, "nearestSensitiveAreaM", 123.5,
                "insideSensitive", false, "protectedWithinCore", 2, "endangeredWithinCore", 3,
                "locationReasons", List.of("저장된 위치 근거"),
                "nearest", List.of(row("kind", "NATURE_RESERVE", "name", "저장된 보호지역", "distanceM", 123.5,
                        "inside", false, "privateToken", "secret")),
                "observations", List.of(row("lat", 35.1, "lng", 127.2)), "privateToken", "secret");
        var original = new AssessmentView(saved.id(), saved.createdAt(), saved.stale(), saved.staleReason(),
                saved.site(), saved.input(), saved.summary(), spatial, saved.resultSnapshot());
        var selection = new IssueAccessService.Selection(
                new IssueAccessService.Context(false, null, false, "AVAILABLE", List.of(), 0), List.of("FIRST1", "NONE"));
        var response = AssessmentResponse.from(original, selection);
        assertThat(response.summary().groupCounts()).containsEntry("FIRST", 1).containsEntry("CHECK", 0)
                .doesNotContainKey("NOT_RELEVANT");
        assertThat(response.summary().locationLevel()).isEqualTo("HIGH");
        assertThat(response.summary().coreRadiusM()).isEqualTo(5000);
        assertThat(response.summary().protectedLayerAvailable()).isTrue();
        assertThat(response.spatial().nearestSensitiveAreaM()).isEqualTo(123.5);
        assertThat(response.summary().speciesWithinCore()).isNull();
        assertThat(response.summary().insideSensitive()).isFalse();
        assertThat(response.summary().protectedWithinCore()).isEqualTo(2);
        assertThat(response.summary().endangeredWithinCore()).isEqualTo(3);
        assertThat(response.summary().locationReasons()).containsExactly("저장된 위치 근거");
        assertThat(response.spatial().nearest()).extracting(AssessmentResponse.NearProtectedArea::name)
                .containsExactly("저장된 보호지역");
        var json = new ObjectMapper().writeValueAsString(response);
        assertThat(json).doesNotContain("observations", "privateToken", "secret", "35.1", "127.2");
    }

    @Test
    void 정상_추천0개와_추천을_보존하지_않은_과거진단을_구분한다() {
        var original = view(Map.of(), Map.of(), List.of(), List.of());
        var context = new IssueAccessService.Context(false, null, false, "AVAILABLE", List.of(), 0);
        var selection = new IssueAccessService.Selection(context, List.of());
        assertThat(AssessmentResponse.from(original, selection).actionSnapshotAvailable()).isFalse();
        original.resultSnapshot().put("recommendations", List.of());
        assertThat(AssessmentResponse.from(original, selection).actionSnapshotAvailable()).isTrue();
    }

    @Test
    void 전체_스냅샷이_null인_과거진단은_현재값으로_채우지_않고_미보존으로_응답한다() {
        var old = new AssessmentView(100L, OffsetDateTime.parse("2026-11-03T00:00:00Z"), false, null,
                SITE_HEADER, Map.of(), Map.of(), Map.of(), null);
        var context = new IssueAccessService.Context(false, null, false, "AVAILABLE", List.of(), 0);
        assertThat(AssessmentResponse.issueAccessRows(old)).isEmpty();
        var response = AssessmentResponse.from(old, new IssueAccessService.Selection(context, List.of()));
        assertThat(response.actionSnapshotAvailable()).isFalse();
        assertThat(response.issues()).isEmpty();
        assertThat(response.pressures()).isEmpty();
        assertThat(response.tableVersions()).isEmpty();
    }

    private static final SiteAccess.SiteHeader SITE_HEADER = new SiteAccess.SiteHeader(9L, 3L, "테스트 사업장");

    private static AssessmentView view(Map<String, Object> input, Map<String, Object> summary,
            List<Map<String, Object>> pressures, List<Map<String, Object>> issues) {
        Map<String, Object> resultSnapshot = new LinkedHashMap<>();
        resultSnapshot.put("pressures", pressures);
        resultSnapshot.put("issues", issues);
        return new AssessmentView(100L, OffsetDateTime.parse("2026-11-03T00:00:00Z"), false, null, SITE_HEADER,
                input, summary, Map.of(), resultSnapshot);
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) row.put((String) kv[i], kv[i + 1]);
        return row;
    }

    @Test
    void 저장된_스냅샷을_프런트_계약_모양으로_옮긴다() {
        // 준비(Given): 저장된 진단 스냅샷 — 압력 하나(CLIMATE), 이슈 하나(ISSUE1, FIRST).
        var input = Map.<String, Object>of("industryCode", "35112", "processText", "공정", "scaleText", "규모",
                "materialText", "원료");
        var industry = row("code", "35112", "name", "섬유제품 제조업", "isicCodes", "1311,1312", "multiIsic", true,
                "multiActivity", false, "energySource", null);
        var summary = Map.<String, Object>of("industry", industry);
        var pressures = List.of(row("code", "CLIMATE", "name", "기후", "driver", "기후 변화", "level", "H4",
                "levelLabel", "높음", "source", "INDUSTRY"));
        var issues = List.of(row("code", "ISSUE1", "name", "이슈1", "group", "FIRST", "pressureLevel", "H4",
                "noLocation", false, "evidence", List.of("H4 수준 압력")));
        AssessmentView view = view(input, summary, pressures, issues);

        // 준비(Given): 유료 전환벽이 꺼져 있어 모든 이슈를 열어 준다.
        var context = new IssueAccessService.Context(false, null, false, "AVAILABLE", List.of(), 0);
        var selection = new IssueAccessService.Selection(context, List.of("ISSUE1"));

        // 실행(When)
        var response = AssessmentResponse.from(view, selection);

        // 검증(Then): id·stale·input·summary.industry·pressures(저장된 driver 포함)·issues(locked·evidence 포함)·issueLimit 이 모두 옮겨져야 한다.
        assertThat(response.id()).isEqualTo(100L);
        assertThat(response.stale()).isFalse();
        assertThat(response.input().industryCode()).isEqualTo("35112");
        assertThat(response.input().processText()).isEqualTo("공정");
        assertThat(response.summary().industry().isicCodes()).isEqualTo("1311,1312");
        assertThat(response.summary().industry().multiIsic()).isTrue();
        assertThat(response.pressures()).hasSize(1);
        assertThat(response.pressures().get(0).code()).isEqualTo("CLIMATE");
        assertThat(response.pressures().get(0).driver()).isEqualTo("기후 변화");
        assertThat(response.issues()).hasSize(1);
        assertThat(response.issues().get(0).locked()).isFalse();
        assertThat(response.issues().get(0).evidence()).containsExactly("H4 수준 압력");
        assertThat(response.issueLimit()).isNull();
        assertThat(response.site().id()).isEqualTo(9L);
        assertThat(response.site().orgId()).isEqualTo(3L);
        assertThat(response.site().name()).isEqualTo("테스트 사업장");
    }

    @Test
    void 유료전환벽에_막힌_이슈는_locked가_true이고_issueLimit이_나온다() {
        // 준비(Given): 이슈 둘(FIRST, CHECK). 무료 열람은 FIRST 하나만 허용된다(openIssueIds 에 ISSUE_FIRST 만 있음).
        var input = Map.<String, Object>of("industryCode", "35112");
        var summary = Map.<String, Object>of("industry", row("code", "35112", "name", "섬유제품 제조업"));
        var pressures = List.<Map<String, Object>>of();
        var issues = List.of(
                row("code", "ISSUE_FIRST", "name", "우선", "group", "FIRST", "pressureLevel", "H4", "noLocation", false,
                        "evidence", List.of("H4 수준 압력")),
                row("code", "ISSUE_CHECK", "name", "확인", "group", "CHECK", "pressureLevel", "M", "noLocation", false));
        AssessmentView view = view(input, summary, pressures, issues);

        var context = new IssueAccessService.Context(true, "FREE", true, "AVAILABLE", List.of("FIRST"), 1);
        var selection = new IssueAccessService.Selection(context, List.of("ISSUE_FIRST"));

        // 실행(When)
        var response = AssessmentResponse.from(view, selection);

        // 검증(Then): ISSUE_FIRST 만 열리고(locked=false), ISSUE_CHECK 는 잠겨야(locked=true, 코드도 비움) 하고,
        // issueLimit 은 1이어야 한다.
        assertThat(response.issues()).extracting(AssessmentResponse.IssueView::code, AssessmentResponse.IssueView::locked)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("ISSUE_FIRST", false),
                        org.assertj.core.groups.Tuple.tuple(null, true));
        assertThat(response.issueLimit()).isEqualTo(1);
        // 검증(Then): 전환벽에 막힌 기업이면, 무료 할당 안에 들어 열린(locked=false) 이슈도 "미리보기"일
        // 뿐이라 근거(evidence)는 내려가면 안 된다 — 목록 공개 여부(locked)만으로는 상세 열람 제한이 안 걸린다.
        assertThat(response.issues().get(0).evidence()).isNull();
    }

    @Test
    void 대조표가_바뀐_뒤_다시_조회해도_저장_당시의_동인과_대조표_버전을_보여준다() {
        // 준비(Given): 버전 A(업종-압력 v1)로 저장한 진단 — 결과 스냅샷에 그때 동인·대조표 버전 라벨이 고정돼 있다.
        var pressures = List.of(row("code", "CLIMATE", "name", "기후", "driver", "그때 동인", "level", "H4",
                "levelLabel", "높음", "source", "INDUSTRY"));
        Map<String, Object> resultSnapshot = new LinkedHashMap<>();
        resultSnapshot.put("pressures", pressures);
        resultSnapshot.put("issues", List.of());
        resultSnapshot.put("tableVersions", List.of(row("kind", "INDUSTRY_PRESSURE", "id", 10L, "label", "업종-압력 v1")));
        var view = new AssessmentView(100L, OffsetDateTime.parse("2026-11-03T00:00:00Z"), false, null, SITE_HEADER,
                Map.of(), Map.of(), Map.of(), resultSnapshot);
        var selection = new IssueAccessService.Selection(
                new IssueAccessService.Context(false, null, false, "AVAILABLE", List.of(), 0), List.of());
        // 준비(Given): 그 뒤 관리자가 버전 B 를 활성화했고 압력 동인 기준정보도 바뀌었다 — 응답 변환은 지금
        // 기준정보·활성 버전을 아예 받지 않으므로(저장된 스냅샷만 읽는다) B 의 값이 끼어들 길이 없다.

        // 실행(When): 재진단 없이 같은 진단을 다시 응답으로 바꾼다.
        var response = AssessmentResponse.from(view, selection);

        // 검증(Then): 압력·이슈 결과와 같은 시점(버전 A)의 동인·버전 라벨이어야 하고, 지금 값(B)이 섞이면 안 된다.
        assertThat(response.pressures().get(0).driver()).isEqualTo("그때 동인");
        assertThat(response.tableVersions()).extracting(AssessmentResponse.TableVersionView::label)
                .containsExactly("업종-압력 v1");
    }

    @Test
    void 동인과_대조표_버전을_고정하지_않은_예전_진단은_지금_값으로_채우지_않는다() {
        // 준비(Given): 결과 스냅샷에 driver·tableVersions 가 없는 예전 진단.
        var pressures = List.of(row("code", "CLIMATE", "name", "기후", "level", "H4", "levelLabel", "높음"));
        AssessmentView view = view(Map.of(), Map.of(), pressures, List.of());
        var selection = new IssueAccessService.Selection(
                new IssueAccessService.Context(false, null, false, "AVAILABLE", List.of(), 0), List.of());

        // 실행(When)
        var response = AssessmentResponse.from(view, selection);

        // 검증(Then): 모르는 과거 값은 비워 두고(동인 null, 버전 목록 빈 배열), 지금 기준정보로 소급해 채우지 않는다.
        assertThat(response.pressures().get(0).driver()).isNull();
        assertThat(response.tableVersions()).isEmpty();
    }

    @Test
    void 무료_제한에_막힌_이슈는_응답_본문에_순위_그룹_잠금표시만_남고_상세는_빠진다() throws Exception {
        // 준비(Given): 이슈 둘(FIRST, CHECK). 무료 열람은 FIRST 하나만 허용된다.
        var input = Map.<String, Object>of("industryCode", "35112");
        var summary = Map.<String, Object>of("industry", row("code", "35112", "name", "섬유제품 제조업"));
        var issues = List.of(
                row("code", "ISSUE_FIRST", "name", "우선", "group", "FIRST", "pressureLevel", "H4", "noLocation", false,
                        "evidence", List.of("H4 수준 압력")),
                row("code", "ISSUE_CHECK", "name", "확인", "group", "CHECK", "pressureLevel", "M", "noLocation", true,
                        "evidence", List.of("M 수준 압력(위치 정보 없음)")));
        AssessmentView view = view(input, summary, List.of(), issues);
        var context = new IssueAccessService.Context(true, "FREE", true, "AVAILABLE", List.of("FIRST"), 1);
        var selection = new IssueAccessService.Selection(context, List.of("ISSUE_FIRST"));

        // 실행(When): 응답으로 바꾼 뒤, 실제로 내려가는 JSON 본문으로 직렬화한다(화면 잠금이 아니라 본문 자체를 본다).
        var response = AssessmentResponse.from(view, selection);
        JsonNode body = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(response));
        JsonNode opened = body.path("issues").get(0);
        JsonNode locked = body.path("issues").get(1);

        // 검증(Then): 잠긴 이슈는 순위·그룹·잠금표시(locked=true)만 있고, 이름·코드·압력수준·위치유무·근거는 본문에 없어야 한다.
        assertThat(locked.path("locked").asBoolean()).isTrue();
        assertThat(locked.path("rank").asInt()).isEqualTo(2);
        assertThat(locked.path("group").asString()).isEqualTo("CHECK");
        for (String hidden : List.of("code", "name", "pressureLevel", "noLocation", "evidence")) {
            assertThat(locked.has(hidden)).as("잠긴 이슈에 %s 가 없어야 한다", hidden).isFalse();
        }
        // 검증(Then): 연 이슈는 locked=false 이고 미리보기(이름·그룹·압력수준)는 그대로 있다. 다만 이 조회는
        // 전환벽에 막힌(limited=true) 기업이라, 무료 할당 안에 든 "미리보기"일 뿐이므로 근거(evidence)는
        // 본문에 없어야 한다 — 목록 공개 여부(locked)만으로는 상세 열람 제한이 안 걸린다.
        assertThat(opened.path("locked").asBoolean()).isFalse();
        assertThat(opened.path("name").asString()).isEqualTo("우선");
        assertThat(opened.path("pressureLevel").asString()).isEqualTo("H4");
        assertThat(opened.has("evidence")).as("전환벽에 막힌 조회의 열린 이슈에 근거가 없어야 한다").isFalse();
    }
}
