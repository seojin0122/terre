package kr.terre.domain.inquiry.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.assessment.application.AssessmentActionService;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.assessment.model.ActionRecommendations.Activity;
import kr.terre.domain.assessment.model.ActionRecommendations.Group;
import kr.terre.domain.inquiry.model.*;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InquiryServiceTest {
    private final Actor corp = new Actor(1, MemberRole.CORP, 10L);
    private final FakeRepository repository = new FakeRepository();
    private final AssessmentService assessments = mock(AssessmentService.class);
    private final AssessmentActionService actions = mock(AssessmentActionService.class);
    private final IssueAccessService issueAccess = mock(IssueAccessService.class);
    private final InquiryService service = new InquiryService(repository, assessments, actions, issueAccess);

    @BeforeEach void current() {
        when(assessments.latest(corp, 7)).thenReturn(Optional.of(view(11, false, true)));
        when(issueAccess.select(eq(corp), anyList())).thenReturn(new IssueAccessService.Selection(null, List.of("I1")));
        when(actions.actions(corp, 11, "priority")).thenReturn(plan());
    }

    @Test void 일반상담은_진단조회없이_접수하고_원문과_기존속성을_저장한다() {
        var general = draft(null, null, null, null);
        var result = service.create(corp, general);
        assertThat(result.id()).isEqualTo(31);
        assertThat(result.status()).isEqualTo(InquiryStatus.NEW);
        assertThat(repository.last).isSameAs(general);
        assertThat(repository.last.message()).isEqualTo(" 문의 원문\n둘째 줄 ");
        verify(assessments, never()).latest(any(), anyLong());
        verify(actions, never()).actions(any(), anyLong(), anyString());
        verify(issueAccess, never()).select(any(), anyList());
    }

    @Test void 현재_최신진단의_열린이슈_그룹_활동만_연결한다() {
        service.create(corp, draft(11L, "I1", "A1", "G1"));
        assertThat(repository.last.assessmentId()).isEqualTo(11);
        assertThat(repository.last.activityGroup()).isEqualTo("G1");
        verify(actions).actions(corp, 11, "priority");
        verify(assessments, never()).saveAssessment(any(), anyLong());
    }

    @Test void 과거진단과_현재입력이_달라진진단_스냅샷없는진단은_거절한다() {
        fails(() -> service.create(corp, draft(10L, "I1", "A1", "G1")), ErrorCode.INVALID_REQUEST);
        when(assessments.latest(corp, 7)).thenReturn(Optional.of(view(11, true, true)));
        fails(() -> service.create(corp, draft(11L, "I1", "A1", "G1")), ErrorCode.INVALID_REQUEST);
        when(assessments.latest(corp, 7)).thenReturn(Optional.of(view(11, false, false)));
        fails(() -> service.create(corp, draft(11L, "I1", "A1", "G1")), ErrorCode.INVALID_REQUEST);
        when(assessments.latest(corp, 7)).thenReturn(Optional.empty());
        fails(() -> service.create(corp, draft(11L, "I1", "A1", "G1")), ErrorCode.INVALID_REQUEST);
        assertThat(repository.last).isNull();
    }

    @Test void 잠긴이슈와_존재하지않는_이슈_그룹_활동은_저장하지않는다() {
        when(issueAccess.select(eq(corp), anyList())).thenReturn(new IssueAccessService.Selection(null, List.of()));
        fails(() -> service.create(corp, draft(11L, "I1", "A1", "G1")), ErrorCode.FORBIDDEN);
        when(issueAccess.select(eq(corp), anyList())).thenReturn(new IssueAccessService.Selection(null, List.of("I1")));
        fails(() -> service.create(corp, draft(11L, "other", null, null)), ErrorCode.INVALID_REQUEST);
        fails(() -> service.create(corp, draft(11L, "I1", "A1", "other")), ErrorCode.INVALID_REQUEST);
        fails(() -> service.create(corp, draft(11L, "I1", "other", "G1")), ErrorCode.INVALID_REQUEST);
        assertThat(repository.last).isNull();
    }

    @Test void 추천그룹이_없는_열린이슈도_일반적인_이슈상담은_가능하다() {
        service.create(corp, draft(11L, "I1", null, null));
        assertThat(repository.last.issueCode()).isEqualTo("I1");
        verify(actions, never()).actions(any(), anyLong(), anyString());
    }

    @Test void 구형요청의_그룹도_최신진단에_실제로_있어야_한다() {
        service.create(corp, draft(null, null, null, "G1"));
        assertThat(repository.last.activityGroup()).isEqualTo("G1");
        repository.last = null;
        fails(() -> service.create(corp, draft(null, null, null, "other")), ErrorCode.INVALID_REQUEST);
        assertThat(repository.last).isNull();
    }

    @Test void 다른기업과_없는사업장은_똑같은404이며_진단내용을_조회하지않는다() {
        repository.siteOwned = false;
        fails(() -> service.create(corp, draft(11L, "I1", "A1", "G1")), ErrorCode.SITE_NOT_FOUND);
        verify(assessments, never()).latest(any(), anyLong());
        assertThat(repository.last).isNull();
    }

    @Test void 기업담당자만_접수하며_소속과_최신회원상태를_재확인한다() {
        for (Actor actor : new Actor[] { null, new Actor(1, MemberRole.ADMIN, 10L),
                new Actor(1, MemberRole.CONSULTANT, null), new Actor(1, MemberRole.CORP, null) }) {
            fails(() -> service.create(actor, draft(null, null, null, null)), ErrorCode.FORBIDDEN);
        }
        repository.submitter = new InquiryRepository.Submitter("CORP", "DISABLED", 10L, true);
        fails(() -> service.create(corp, draft(null, null, null, null)), ErrorCode.ACCOUNT_DISABLED);
        repository.submitter = new InquiryRepository.Submitter("CORP", "ACTIVE", 20L, true);
        fails(() -> service.create(corp, draft(null, null, null, null)), ErrorCode.FORBIDDEN);
        repository.submitter = new InquiryRepository.Submitter("ADMIN", "ACTIVE", 10L, true);
        fails(() -> service.create(corp, draft(null, null, null, null)), ErrorCode.FORBIDDEN);
        assertThat(repository.last).isNull();
    }

    private static AssessmentService.AssessmentView view(long id, boolean stale, boolean recorded) {
        Map<String, Object> result = recorded
                ? Map.of("recommendations", List.of(), "issues", List.of(Map.of("code", "I1", "group", "FIRST")))
                : Map.of("issues", List.of(Map.of("code", "I1", "group", "FIRST")));
        return new AssessmentService.AssessmentView(id, OffsetDateTime.now(), stale, null,
                new SiteAccess.SiteHeader(7, 10, "사업장"), Map.of(), Map.of(), Map.of(), result);
    }

    private static AssessmentActionService.ActionPlanView plan() {
        return new AssessmentActionService.ActionPlanView("priority", List.of(new Group("G1", "활동", "I1", "이슈", "FIRST",
                "우선 확인", "높음", "낮음", List.of(), List.of(new Activity("A1", "활동명", "완화", "낮음", "높음", null, null, null)))),
                "저장된 대조표", null, null);
    }

    private static InquiryDraft draft(Long assessment, String issue, String activity, String group) {
        return new InquiryDraft(InquiryType.PROJECT, group, 7L, "담당자", "qa@example.invalid", "미정",
                " 문의 원문\n둘째 줄 ", true, assessment, issue, activity);
    }

    private static void fails(Runnable run, ErrorCode code) {
        assertThatThrownBy(run::run).isInstanceOfSatisfying(CustomException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    private static class FakeRepository implements InquiryRepository {
        Submitter submitter = new Submitter("CORP", "ACTIVE", 10L, true);
        boolean siteOwned = true;
        InquiryDraft last;
        @Override public Optional<Submitter> submitter(long id) { return Optional.ofNullable(submitter); }
        @Override public boolean lockSite(long site, long org) { return siteOwned; }
        @Override public InquiryReceipt create(long org, long member, InquiryDraft draft, LocalDate day) {
            last = draft;
            return new InquiryReceipt(31, TicketNumber.of(day, 1), InquiryStatus.NEW);
        }
    }
}
