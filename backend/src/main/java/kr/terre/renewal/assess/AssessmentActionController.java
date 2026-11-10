package kr.terre.renewal.assess;

import java.util.List;
import kr.terre.domain.assessment.application.AssessmentActionService;
import kr.terre.domain.assessment.application.AssessmentActionService.ActionPlanView;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController("renewalAssessAssessmentActionController")
@RequestMapping("/api/v1/renewal/assessments")
@RequiredArgsConstructor
public class AssessmentActionController {
    private final AssessmentActionService service;

    @GetMapping("/{id}/actions")
    public ActionPlanResponse actions(@CurrentActor Actor actor, @PathVariable("id") long id,
            @RequestParam(defaultValue = "priority") String sort) {
        return ActionPlanResponse.from(service.actions(actor, id, sort));
    }

    public record ActionPlanResponse(String sort, List<GroupResponse> groups, String source, Integer lockedGroups, Integer lockedIssues) {
        static ActionPlanResponse from(ActionPlanView view) {
            return new ActionPlanResponse(view.sort(), view.groups().stream().map(group -> new GroupResponse(group.code(),
                    group.name(), group.issueCode(), group.issueName(), group.issueGroup(), group.issueGroupName(),
                    group.effect(), group.difficulty(), group.steps(), group.activities().stream().map(activity ->
                            new ActivityResponse(activity.code(), activity.name(), activity.mitigationStep(), activity.difficulty(),
                                    activity.effect(), activity.ecosystem(), activity.description(), activity.execAvailable())).toList())).toList(),
                    view.source(), view.lockedGroups(), view.lockedIssues());
        }
    }
    public record GroupResponse(String code, String name, String issueCode, String issueName, String issueGroup,
            String issueGroupName, String effect, String difficulty, List<String> steps, List<ActivityResponse> activities) {}
    public record ActivityResponse(String code, String name, String mitigationStep, String difficulty, String effect,
            String ecosystem, String description, String execAvailable) {}
}
