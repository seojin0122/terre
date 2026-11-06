package kr.terre.domain.assessment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.assessment.model.ActionRecommendationRepository;
import kr.terre.domain.assessment.model.ActionRecommendationRepository.Stored;
import kr.terre.domain.assessment.model.ActionRecommendations.Recommendation;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.domain.setting.application.IssueAccessService.Context;
import kr.terre.domain.setting.application.IssueAccessService.Selection;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;

class AssessmentActionServiceTest {
    private static final Actor CORP = new Actor(1, MemberRole.CORP, 10L);
    private final ActionRecommendationRepository repository = mock(ActionRecommendationRepository.class);
    private final SiteAccess sites = mock(SiteAccess.class);
    private final IssueAccessService issueAccess = mock(IssueAccessService.class);
    private final AssessmentActionService service = new AssessmentActionService(repository, sites, issueAccess);

    @Test
    void 저장된_추천_속성과_출처만_반환하며_현재_활동표나_저장경로를_다시_사용하지_않는다() {
        var stored = stored(true, List.of(row("A1", "I1", "복원", "높음")), versions());
        arrange(stored, false, List.of("I1", "I2", "I3"));

        var result = service.actions(CORP, 7, "priority");

        assertThat(result.sort()).isEqualTo("priority");
        assertThat(result.groups().get(0).activities().get(0).name()).isEqualTo("A1 진단 당시 활동");
        assertThat(result.groups().get(0).activities().get(0).description()).isEqualTo("당시 설명");
        assertThat(result.source()).isEqualTo("진단 당시 이슈-활동 대조표: 이전 표 · v0.6 · 기준일 2026-10-14");
        assertThat(result.lockedGroups()).isNull();
        assertThat(result.lockedIssues()).isNull();
        verify(repository).find(7);
        verify(sites).headerOf(CORP, 20);
        verify(issueAccess).select(CORP, List.of(new IssueAccessService.Issue("I1", 1, "FIRST"),
                new IssueAccessService.Issue("I2", 2, "CHECK"), new IssueAccessService.Issue("I3", 3, "REFERENCE")));
        verifyNoMoreInteractions(repository, sites, issueAccess);
    }

    @Test
    void 미보존_과거진단은_현재추천으로_채우지_않고_빈목록과_재진단_안내를_준다() {
        arrange(stored(false, List.of(row("A1", "I1", "복원", "높음")), versions()), false, List.of("I1"));
        var result = service.actions(CORP, 7, "priority");
        assertThat(result.groups()).isEmpty();
        assertThat(result.source()).contains("활동 상세를 보존하지", "재진단").doesNotContain("이전 표");
    }

    @Test
    void 추천_영건을_정상저장한_진단은_미보존_과거진단과_구분한다() {
        arrange(stored(true, List.of(), versions()), false, List.of("I1"));
        var result = service.actions(CORP, 7, "effect");
        assertThat(result.groups()).isEmpty();
        assertThat(result.source()).contains("진단 당시 이슈-활동 대조표", "이전 표").doesNotContain("재진단");
    }

    @Test
    void 무료잠금은_서버에서_숨긴뒤_그룹수와_중복없는_이슈수를_구분한다() {
        arrange(stored(true, List.of(row("A1", "I1", "열린 그룹", "보통"), row("A2", "I2", "숨긴 가", "높음"),
                row("A3", "I2", "숨긴 나", "높음"), row("A4", "I3", "숨긴 다", "높음")), versions()), true, List.of("I1"));
        var result = service.actions(CORP, 7, "effect");
        assertThat(result.groups()).hasSize(1).allMatch(group -> group.issueCode().equals("I1"));
        assertThat(result.groups().get(0).activities()).extracting(activity -> activity.code()).containsExactly("A1");
        assertThat(result.lockedGroups()).isEqualTo(3);
        assertThat(result.lockedIssues()).isEqualTo(2);
    }

    @Test
    void 제한중이어도_모두_열렸다면_잠금수는_null이_아니라_영이다() {
        arrange(stored(true, List.of(row("A1", "I1", "복원", "높음")), versions()), true, List.of("I1"));
        var result = service.actions(CORP, 7, "difficulty");
        assertThat(result.lockedGroups()).isZero();
        assertThat(result.lockedIssues()).isZero();
    }

    @Test
    void 다른기업_사업장에_대한_404를_그대로_전달하고_잠금과_추천을_조회하지_않는다() {
        when(repository.find(7)).thenReturn(Optional.of(stored(true, List.of(), versions())));
        var denied = new CustomException(ErrorCode.SITE_NOT_FOUND);
        when(sites.headerOf(CORP, 20)).thenThrow(denied);
        assertThatThrownBy(() -> service.actions(CORP, 7, "priority")).isSameAs(denied);
        verifyNoInteractions(issueAccess);
    }

    @Test
    void 없는진단은_404이며_사업장이나_현재기준을_대신_찾지_않는다() {
        when(repository.find(7)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.actions(CORP, 7, "priority"))
                .isInstanceOfSatisfying(CustomException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ASSESSMENT_NOT_FOUND));
        verifyNoInteractions(sites, issueAccess);
    }

    @Test
    void 지원하지않는_정렬은_거절하며_읽을수없는_추천으로_대체하지_않는다() {
        when(repository.find(7)).thenReturn(Optional.of(stored(true, List.of(), versions())));
        for (String sort : new String[]{null, "", "rank", "EFFECT"}) {
            assertThatThrownBy(() -> service.actions(CORP, 7, sort))
                    .isInstanceOfSatisfying(CustomException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
        }
        verifyNoInteractions(issueAccess);
    }

    @Test
    void 당시버전이_없거나_일부누락이어도_현재버전으로_소급보충하지_않는다() {
        arrange(stored(true, List.of(), List.of()), false, List.of("I1"));
        assertThat(service.actions(CORP, 7, "priority").source()).isEqualTo("진단 당시 저장한 활동 후보 · 대조표 버전 미기록");
        Map<String, Object> missing = new LinkedHashMap<>();
        missing.put("kind", "ISSUE_ACTIVITY"); missing.put("label", "고정한 표");
        missing.put("dataVersion", null); missing.put("refDate", null);
        when(repository.find(7)).thenReturn(Optional.of(stored(true, List.of(), List.of(missing))));
        assertThat(service.actions(CORP, 7, "priority").source()).isEqualTo("진단 당시 이슈-활동 대조표: 고정한 표");
    }

    @Test
    void 조회자가_정렬을_바꿔도_저장된_추천순서와_속성은_바뀌지_않는다() {
        var rows = new ArrayList<>(List.of(row("A1", "I1", "가", "낮음"), row("A2", "I2", "나", "높음")));
        var original = List.copyOf(rows);
        arrange(stored(true, rows, versions()), false, List.of("I1", "I2", "I3"));
        assertThat(service.actions(CORP, 7, "effect").groups()).extracting(group -> group.code()).containsExactly("나", "가");
        assertThat(service.actions(CORP, 7, "priority").groups()).extracting(group -> group.code()).containsExactly("가", "나");
        assertThat(rows).containsExactlyElementsOf(original);
    }

    private void arrange(Stored stored, boolean limited, List<String> opened) {
        when(repository.find(7)).thenReturn(Optional.of(stored));
        var context = new Context(limited, "FREE", limited, "AVAILABLE", List.of("FIRST", "CHECK"), 3);
        when(issueAccess.select(eq(CORP), anyList())).thenReturn(new Selection(context, opened));
    }
    private static Stored stored(boolean recorded, List<Recommendation> rows, List<Map<String, Object>> versions) {
        return new Stored(20, recorded, rows, List.of(Map.of("code", "I1", "group", "FIRST"),
                Map.of("code", "I2", "group", "CHECK"), Map.of("code", "I3", "group", "REFERENCE")), versions);
    }
    private static List<Map<String, Object>> versions() {
        return List.of(Map.of("kind", "ISSUE_ACTIVITY", "label", "이전 표", "dataVersion", "v0.6", "refDate", "2026-10-14"));
    }
    private static Recommendation row(String code, String issue, String group, String effect) {
        String issueGroup = "I1".equals(issue) ? "FIRST" : "I2".equals(issue) ? "CHECK" : "REFERENCE";
        return new Recommendation(code, issue, issue + " 당시 이름", issueGroup, issueGroup + " 당시 이름",
                code + " 진단 당시 활동", group, "복원", "낮음", effect, "하천", "당시 설명", "상담 후 확인", 1, null);
    }
}
