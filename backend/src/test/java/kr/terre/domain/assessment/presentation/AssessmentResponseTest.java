package kr.terre.domain.assessment.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.assessment.application.AssessmentService.AssessmentView;
import kr.terre.domain.setting.application.IssueAccessService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class AssessmentResponseTest {

    private static AssessmentView view(Map<String, Object> input, Map<String, Object> summary,
            List<Map<String, Object>> pressures, List<Map<String, Object>> issues) {
        Map<String, Object> resultSnapshot = new LinkedHashMap<>();
        resultSnapshot.put("pressures", pressures);
        resultSnapshot.put("issues", issues);
        return new AssessmentView(100L, OffsetDateTime.parse("2026-11-03T00:00:00Z"), false, null, input, summary,
                Map.of(), resultSnapshot);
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
        var pressures = List.of(row("code", "CLIMATE", "name", "기후", "level", "H4", "levelLabel", "높음",
                "source", "INDUSTRY"));
        var issues = List.of(row("code", "ISSUE1", "name", "이슈1", "group", "FIRST", "pressureLevel", "H4",
                "noLocation", false));
        AssessmentView view = view(input, summary, pressures, issues);

        // 준비(Given): 유료 전환벽이 꺼져 있어 모든 이슈를 열어 준다.
        var context = new IssueAccessService.Context(false, null, false, "AVAILABLE", List.of(), 0);
        var selection = new IssueAccessService.Selection(context, List.of("ISSUE1"));

        // 실행(When)
        var response = AssessmentResponse.from(view, selection, Map.of("CLIMATE", "기후 변화"), List.of());

        // 검증(Then): id·stale·input·summary.industry·pressures(driver 포함)·issues(open 포함)·issueLimit 이 모두 옮겨져야 한다.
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
        assertThat(response.issueLimit()).isNull();
    }

    @Test
    void 유료전환벽에_막힌_이슈는_locked가_true이고_issueLimit이_나온다() {
        // 준비(Given): 이슈 둘(FIRST, CHECK). 무료 열람은 FIRST 하나만 허용된다(openIssueIds 에 ISSUE_FIRST 만 있음).
        var input = Map.<String, Object>of("industryCode", "35112");
        var summary = Map.<String, Object>of("industry", row("code", "35112", "name", "섬유제품 제조업"));
        var pressures = List.<Map<String, Object>>of();
        var issues = List.of(
                row("code", "ISSUE_FIRST", "name", "우선", "group", "FIRST", "pressureLevel", "H4", "noLocation", false),
                row("code", "ISSUE_CHECK", "name", "확인", "group", "CHECK", "pressureLevel", "M", "noLocation", false));
        AssessmentView view = view(input, summary, pressures, issues);

        var context = new IssueAccessService.Context(true, "FREE", true, "AVAILABLE", List.of("FIRST"), 1);
        var selection = new IssueAccessService.Selection(context, List.of("ISSUE_FIRST"));

        // 실행(When)
        var response = AssessmentResponse.from(view, selection, Map.of(), List.of());

        // 검증(Then): ISSUE_FIRST 만 열리고(locked=false), ISSUE_CHECK 는 잠겨야(locked=true, 코드도 비움) 하고,
        // issueLimit 은 1이어야 한다.
        assertThat(response.issues()).extracting(AssessmentResponse.IssueView::code, AssessmentResponse.IssueView::locked)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("ISSUE_FIRST", false),
                        org.assertj.core.groups.Tuple.tuple(null, true));
        assertThat(response.issueLimit()).isEqualTo(1);
    }

    @Test
    void 무료_제한에_막힌_이슈는_응답_본문에_순위_그룹_잠금표시만_남고_상세는_빠진다() throws Exception {
        // 준비(Given): 이슈 둘(FIRST, CHECK). 무료 열람은 FIRST 하나만 허용된다.
        var input = Map.<String, Object>of("industryCode", "35112");
        var summary = Map.<String, Object>of("industry", row("code", "35112", "name", "섬유제품 제조업"));
        var issues = List.of(
                row("code", "ISSUE_FIRST", "name", "우선", "group", "FIRST", "pressureLevel", "H4", "noLocation", false),
                row("code", "ISSUE_CHECK", "name", "확인", "group", "CHECK", "pressureLevel", "M", "noLocation", true));
        AssessmentView view = view(input, summary, List.of(), issues);
        var context = new IssueAccessService.Context(true, "FREE", true, "AVAILABLE", List.of("FIRST"), 1);
        var selection = new IssueAccessService.Selection(context, List.of("ISSUE_FIRST"));

        // 실행(When): 응답으로 바꾼 뒤, 실제로 내려가는 JSON 본문으로 직렬화한다(화면 잠금이 아니라 본문 자체를 본다).
        var response = AssessmentResponse.from(view, selection, Map.of(), List.of());
        JsonNode body = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(response));
        JsonNode opened = body.path("issues").get(0);
        JsonNode locked = body.path("issues").get(1);

        // 검증(Then): 잠긴 이슈는 순위·그룹·잠금표시(locked=true)만 있고, 이름·코드·압력수준·위치유무는 본문에 없어야 한다.
        assertThat(locked.path("locked").asBoolean()).isTrue();
        assertThat(locked.path("rank").asInt()).isEqualTo(2);
        assertThat(locked.path("group").asString()).isEqualTo("CHECK");
        for (String hidden : List.of("code", "name", "pressureLevel", "noLocation")) {
            assertThat(locked.has(hidden)).as("잠긴 이슈에 %s 가 없어야 한다", hidden).isFalse();
        }
        // 검증(Then): 연 이슈는 locked=false 이고 미리보기(이름·그룹·압력수준)는 그대로 있다.
        assertThat(opened.path("locked").asBoolean()).isFalse();
        assertThat(opened.path("name").asString()).isEqualTo("우선");
        assertThat(opened.path("pressureLevel").asString()).isEqualTo("H4");
    }
}
