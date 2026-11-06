package kr.terre.domain.inquiry.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import kr.terre.domain.assessment.application.AssessmentActionService;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.inquiry.model.InquiryDraft;
import kr.terre.domain.inquiry.model.InquiryReceipt;
import kr.terre.domain.inquiry.model.InquiryRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 문의는 현재 열람 가능한 진단에만 연결한다. 일반 상담은 진단 유무와 관계없이 받는다. */
@Service
@RequiredArgsConstructor
public class InquiryService {
    private final InquiryRepository repository;
    private final AssessmentService assessments;
    private final AssessmentActionService actions;
    private final IssueAccessService issueAccess;

    @RequireRole(MemberRole.CORP)
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InquiryReceipt create(Actor actor, InquiryDraft draft) {
        if (actor == null || actor.role() != MemberRole.CORP || actor.memberId() <= 0
                || actor.orgId() == null || actor.orgId() <= 0) throw new CustomException(ErrorCode.FORBIDDEN);
        var submitter = repository.submitter(actor.memberId()).orElseThrow(() -> new CustomException(ErrorCode.FORBIDDEN));
        if ("DISABLED".equals(submitter.status())) throw new CustomException(ErrorCode.ACCOUNT_DISABLED);
        if (!"ACTIVE".equals(submitter.status()) || !"CORP".equals(submitter.role()) || !submitter.organizationPresent()
                || !Objects.equals(actor.orgId(), submitter.orgId())) throw new CustomException(ErrorCode.FORBIDDEN);
        if (draft == null) throw new CustomException(ErrorCode.INVALID_REQUEST);
        if (draft.siteId() != null && !repository.lockSite(draft.siteId(), actor.orgId()))
            throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        if (draft.contextual()) checkContext(actor, draft);
        return repository.create(actor.orgId(), actor.memberId(), draft, LocalDate.now());
    }

    private void checkContext(Actor actor, InquiryDraft draft) {
        var latest = assessments.latest(actor, draft.siteId()).orElseThrow(InquiryService::currentDiagnosisRequired);
        if (latest.stale() || draft.assessmentId() != null && draft.assessmentId() != latest.id()
                || latest.resultSnapshot() == null || !(latest.resultSnapshot().get("recommendations") instanceof List<?>))
            throw currentDiagnosisRequired();
        // 활동이 없는 이슈도 상담할 수 있으므로, 그룹의 존재만으로 이슈 권한을 추정하지 않는다.
        var issues = issues(latest.resultSnapshot());
        var opened = issueAccess.select(actor, issues).openIssueIds();
        if (draft.issueCode() != null) {
            var selected = issues.stream().filter(row -> draft.issueCode().equals(row.id())).findFirst();
            if (selected.isEmpty() || !List.of("FIRST", "CHECK", "REFERENCE", "INCALCULABLE").contains(selected.get().group()))
                throw new CustomException(ErrorCode.INVALID_REQUEST, "선택한 이슈를 현재 진단에서 확인할 수 없습니다.");
            if (!opened.contains(draft.issueCode())) throw new CustomException(ErrorCode.FORBIDDEN);
        }
        if (draft.activityGroup() == null) return;
        var plan = actions.actions(actor, latest.id(), "priority");
        var matching = plan.groups().stream().filter(group -> draft.activityGroup().equals(group.code())
                && opened.contains(group.issueCode())
                && (draft.issueCode() == null || draft.issueCode().equals(group.issueCode()))).toList();
        if (matching.isEmpty()) throw new CustomException(ErrorCode.INVALID_REQUEST, "선택한 관심 활동을 현재 진단에서 확인할 수 없습니다.");
        if (draft.activityCode() != null && matching.stream().flatMap(group -> group.activities().stream())
                .noneMatch(activity -> draft.activityCode().equals(activity.code())))
            throw new CustomException(ErrorCode.INVALID_REQUEST, "선택한 활동을 현재 진단에서 확인할 수 없습니다.");
    }

    private static List<IssueAccessService.Issue> issues(Map<String, Object> snapshot) {
        if (!(snapshot.get("issues") instanceof List<?> rows)) throw currentDiagnosisRequired();
        List<IssueAccessService.Issue> out = new ArrayList<>();
        for (Object raw : rows) {
            if (!(raw instanceof Map<?, ?> row) || !(row.get("code") instanceof String code)
                    || !(row.get("group") instanceof String group)) throw currentDiagnosisRequired();
            out.add(new IssueAccessService.Issue(code, out.size() + 1, group));
        }
        return out;
    }

    private static CustomException currentDiagnosisRequired() {
        return new CustomException(ErrorCode.INVALID_REQUEST, "현재 사업장 정보로 만든 최신 진단을 선택해 주세요. 일반 상담은 진단 없이 문의할 수 있습니다.");
    }
}
