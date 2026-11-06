package kr.terre.domain.setting.application;

import static org.assertj.core.api.Assertions.*;
import java.util.List;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.setting.model.IssueAccessRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;

class IssueAccessServiceTest {
    private final List<IssueAccessService.Issue> rows=List.of(new IssueAccessService.Issue("one",1,"FIRST"),
            new IssueAccessService.Issue("not-relevant",2,"NOT_RELEVANT"));
    @Test void 실제플랜이_무료일때만_유효정책에따라_선별한다() {
        var service=new IssueAccessService(org->new IssueAccessRepository.Snapshot("true","FIRST","0","FREE"));
        assertThat(service.select(new Actor(1,MemberRole.CORP,1L),rows).openIssueIds()).isEmpty();
        assertThat(service.select(new Actor(2,MemberRole.CONSULTANT,null),rows).openIssueIds()).hasSize(2);
        assertThat(service.select(new Actor(3,MemberRole.ADMIN,null),rows).openIssueIds()).hasSize(2);
    }
    @Test void 유료기업은_손상정책에도_원래목록을_열고_미등록플랜은_닫는다() {
        var pro=new IssueAccessService(org->new IssueAccessRepository.Snapshot("invalid","FIRST","3","PRO"));
        assertThat(pro.select(new Actor(1,MemberRole.CORP,1L),rows).openIssueIds()).containsExactly("one","not-relevant");
        var unknown=new IssueAccessService(org->new IssueAccessRepository.Snapshot("false","FIRST","3","UNKNOWN"));
        assertThat(unknown.select(new Actor(1,MemberRole.CORP,1L),rows).openIssueIds()).isEmpty();
    }
    @Test void 소속기업없는_기업요청과_중복이슈입력을_거절한다() {
        var service=new IssueAccessService(org->new IssueAccessRepository.Snapshot(null,null,null,"FREE"));
        assertThatThrownBy(()->service.context(new Actor(1,MemberRole.CORP,null))).isInstanceOf(CustomException.class);
        assertThatThrownBy(()->service.select(new Actor(1,MemberRole.CORP,1L),List.of(rows.get(0),rows.get(0))))
                .isInstanceOf(CustomException.class);
    }
}
