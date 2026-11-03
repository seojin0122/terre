package kr.terre.domain.assessment.presentation;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.reference.application.PressureTypeQueryService;
import kr.terre.domain.reference.application.CurrentReferenceVersions;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 사업장 하나의 진단(압력 13개·이슈별 확인 우선 그룹) 저장·최신 조회. 업무 규칙은 서비스(AOP 포함)가 맡는다. */
@RestController
@RequestMapping("/api/v1/sites/{id}/assessments")
@RequiredArgsConstructor
public class AssessmentController {

    private final AssessmentService service;
    // 결과·추천·보고서가 같은 이슈를 열도록 쓰는 공개 경계(무료/유료 이슈 상세 열람 제한). setting 도메인.
    private final IssueAccessService issueAccess;
    // 압력 종류의 자연 변화 동인(driver) 표시용 조회. reference 도메인 공개 서비스.
    private final PressureTypeQueryService pressureTypes;
    // 대조표 버전 표시(라벨)용 조회. reference 도메인 공개 서비스.
    private final CurrentReferenceVersions tableVersions;

    /** 최신 진단 조회. 진단한 적 있으면 200, 없으면 204(본문 없음). */
    @GetMapping("/latest")
    public ResponseEntity<AssessmentResponse> latest(@CurrentActor Actor actor, @PathVariable("id") long id) {
        return service.latest(actor, id)
                .map(view -> ResponseEntity.ok(toResponse(actor, view)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** 지금 사업장 정보로 진단을 실행하고 저장한다. 201 과 방금 저장한 결과를 돌려준다. */
    @PostMapping
    public ResponseEntity<AssessmentResponse> run(@CurrentActor Actor actor, @PathVariable("id") long id) {
        var view = service.saveAssessment(actor, id);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(actor, view));
    }

    private AssessmentResponse toResponse(Actor actor, AssessmentService.AssessmentView view) {
        List<IssueAccessService.Issue> issueRows = AssessmentResponse.issueAccessRows(view);
        IssueAccessService.Selection selection = issueAccess.select(actor, issueRows);
        Map<String, String> driverByCode = pressureTypes.all().stream()
                .collect(Collectors.toMap(p -> p.code(), p -> p.driver()));
        return AssessmentResponse.from(view, selection, driverByCode, tableVersions.allActive());
    }
}
