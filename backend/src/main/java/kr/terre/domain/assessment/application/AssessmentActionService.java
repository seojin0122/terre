package kr.terre.domain.assessment.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kr.terre.domain.assessment.model.ActionRecommendationRepository;
import kr.terre.domain.assessment.model.ActionRecommendations;
import kr.terre.domain.assessment.model.ActionRecommendations.Group;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 저장된 진단의 활동을 읽는다. 현재 추천으로 쓸 수 있는지는 최신 진단·입력 버전과 별도로 확인한다. */
@Service
@RequiredArgsConstructor
public class AssessmentActionService {
    private final ActionRecommendationRepository repository;
    private final SiteAccess sites;
    private final IssueAccessService issueAccess;

    @RequireRole({MemberRole.CORP, MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ActionPlanView actions(Actor actor, long assessmentId, String sort) {
        var stored = repository.find(assessmentId).orElseThrow(() -> new CustomException(ErrorCode.ASSESSMENT_NOT_FOUND));
        sites.headerOf(actor, stored.siteId());
        if (sort == null || !List.of("priority", "effect", "difficulty").contains(sort)) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "활동 정렬은 priority, effect, difficulty 중에서 골라 주세요.");
        }
        List<IssueAccessService.Issue> issues = new ArrayList<>();
        for (int i = 0; i < stored.issues().size(); i++) {
            var row = stored.issues().get(i);
            issues.add(new IssueAccessService.Issue(text(row, "code"), i + 1, text(row, "group")));
        }
        var selection = issueAccess.select(actor, issues);
        List<Group> groups = stored.recorded() ? ActionRecommendations.groups(stored.recommendations()) : List.of();
        Integer lockedGroups = null;
        Integer lockedIssues = null;
        if (selection.context().limited()) {
            var opened = selection.openIssueIds();
            var shown = groups.stream().filter(group -> opened.contains(group.issueCode())).toList();
            lockedGroups = groups.size() - shown.size();
            lockedIssues = (int) groups.stream().map(Group::issueCode).filter(code -> !opened.contains(code)).distinct().count();
            groups = shown;
        }
        return new ActionPlanView(sort, ActionRecommendations.sorted(groups, sort), source(stored), lockedGroups, lockedIssues);
    }

    private static String source(ActionRecommendationRepository.Stored stored) {
        if (!stored.recorded()) return "이전 진단은 활동 상세를 보존하지 않았습니다. 현재 기준의 활동 후보는 재진단 후 확인해 주세요.";
        return stored.tableVersions().stream().filter(row -> "ISSUE_ACTIVITY".equals(text(row, "kind")))
                .findFirst().map(row -> "진단 당시 이슈-활동 대조표: " + text(row, "label")
                        + (row.get("dataVersion") == null ? "" : " · " + row.get("dataVersion"))
                        + (row.get("refDate") == null ? "" : " · 기준일 " + row.get("refDate")))
                .orElse("진단 당시 저장한 활동 후보 · 대조표 버전 미기록");
    }

    private static String text(Map<String, Object> row, String key) {
        return row.get(key) == null ? null : row.get(key).toString();
    }

    public record ActionPlanView(String sort, List<Group> groups, String source, Integer lockedGroups, Integer lockedIssues) {}
}
