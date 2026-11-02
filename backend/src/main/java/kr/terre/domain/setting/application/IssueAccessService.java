package kr.terre.domain.setting.application;

import java.util.List;
import kr.terre.domain.setting.model.FreeIssuePolicy;
import kr.terre.domain.setting.model.IssueAccessRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 결과·추천·보고서가 같은 이슈를 열도록 쓰는 공개 경계. 실제 결과 조회 API는 만들지 않는다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class IssueAccessService {
    private final IssueAccessRepository repository;
    public record Issue(String id,int rank,String group) {}
    public record Context(boolean paywallEnabled,String organizationPlan,boolean limited,String status,
                          List<String> freeIssueGroups,int freeIssueLimit) {}
    public record Selection(Context context,List<String> openIssueIds) {}
    private record Snapshot(FreeIssuePolicy policy,Context context) {}

    public Context context(Actor actor) { return snapshot(actor).context(); }
    public Selection select(Actor actor,List<Issue> rows) {
        var snapshot=snapshot(actor);
        try {
            if(rows==null) throw new IllegalArgumentException();
            var issues=rows.stream().map(i->new FreeIssuePolicy.Issue(i.id(),i.rank(),i.group())).toList();
            return new Selection(snapshot.context(),snapshot.policy().openIssueIds(issues,snapshot.context().limited()));
        } catch(IllegalArgumentException | NullPointerException ex) {
            throw new CustomException(ErrorCode.INVALID_REQUEST,"한 진단의 중복 없는 이슈 목록을 지정해 주세요.");
        }
    }
    private Snapshot snapshot(Actor actor) {
        if(actor==null || actor.role()==null) throw new CustomException(ErrorCode.FORBIDDEN);
        boolean corporate=actor.role().name().equals("CORP");
        if(corporate && (actor.orgId()==null || actor.orgId()<=0)) throw new CustomException(ErrorCode.FORBIDDEN);
        var raw=repository.find(corporate?actor.orgId():null);
        if(corporate && raw.organizationPlan()==null) throw new CustomException(ErrorCode.FORBIDDEN);
        var policy=FreeIssuePolicy.read(raw.paywallEnabled(),raw.freeIssueGroups(),raw.freeIssueLimit());
        boolean knownPlan=!corporate || "FREE".equals(raw.organizationPlan()) || "PRO".equals(raw.organizationPlan());
        boolean limited=corporate && !"PRO".equals(raw.organizationPlan()) && (policy.paywallEnabled() || !knownPlan);
        if(!knownPlan) policy=new FreeIssuePolicy(true,List.of(),0,false);
        return new Snapshot(policy,new Context(policy.paywallEnabled(),corporate?raw.organizationPlan():null,limited,
                policy.valid()?"AVAILABLE":"INVALID",policy.freeIssueGroups(),policy.freeIssueLimit()));
    }
}
