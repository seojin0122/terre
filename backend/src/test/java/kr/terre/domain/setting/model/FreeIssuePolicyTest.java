package kr.terre.domain.setting.model;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FreeIssuePolicyTest {
    private final List<FreeIssuePolicy.Issue> rows=List.of(new FreeIssuePolicy.Issue("reference",4,"REFERENCE"),
            new FreeIssuePolicy.Issue("not-relevant",2,"NOT_RELEVANT"),new FreeIssuePolicy.Issue("second",3,"FIRST"),
            new FreeIssuePolicy.Issue("first",1,"FIRST"),new FreeIssuePolicy.Issue("unknown",5,null));

    @Test void 기본은_전체무료이고_제한을켜면_FIRST_상위3건이다() {
        var policy=FreeIssuePolicy.read(null,null,null);
        assertThat(policy.paywallEnabled()).isFalse();
        assertThat(policy.freeIssueGroups()).containsExactly("FIRST");
        assertThat(policy.freeIssueLimit()).isEqualTo(3);
        assertThat(policy.openIssueIds(rows,true)).containsExactly("first","second");
        assertThat(policy.openIssueIds(rows,false)).containsExactly("reference","not-relevant","second","first","unknown");
    }
    @Test void ALL은_순위대로_고르며_해당없음과_그룹미제공을_제외한다() {
        var policy=FreeIssuePolicy.validated(true,List.of("ALL"),BigDecimal.valueOf(3));
        assertThat(policy.openIssueIds(rows,true)).containsExactly("first","second","reference");
        assertThat(FreeIssuePolicy.validated(true,List.of("ALL"),BigDecimal.ZERO).openIssueIds(rows,true)).isEmpty();
        assertThat(FreeIssuePolicy.validated(true,List.of("CHECK","REFERENCE"),BigDecimal.valueOf(1000)).openIssueIds(rows,true))
                .containsExactly("reference");
    }
    @Test void 그룹_중복_ALL혼합_해당없음_미등록그룹과_소수_범위초과를_거절한다() {
        for(List<String> groups:List.of(List.of("FIRST","FIRST"),List.of("ALL","FIRST"),List.of("NOT_RELEVANT"),List.of("missing")))
            assertThatThrownBy(()->FreeIssuePolicy.validated(true,groups,BigDecimal.ONE)).isInstanceOf(IllegalArgumentException.class);
        for(String limit:List.of("-1","1001","0.5"))
            assertThatThrownBy(()->FreeIssuePolicy.validated(true,List.of("FIRST"),new BigDecimal(limit))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new FreeIssuePolicy(true,List.of("ALL"),-1,true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new FreeIssuePolicy(true,List.of("ALL","FIRST"),1,true)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void 잘못저장된정책은_무료범위를닫고_제한없는_조회는_유지한다() {
        for(String limit:List.of("-1","1001","1.5","NaN","Infinity","")) {
            var policy=FreeIssuePolicy.read("true","FIRST",limit);
            assertThat(policy.valid()).isFalse();
            assertThat(policy.openIssueIds(rows,true)).isEmpty();
            assertThat(policy.openIssueIds(rows,false)).hasSize(rows.size());
        }
        assertThat(FreeIssuePolicy.read("yes","FIRST","3").valid()).isFalse();
        assertThat(FreeIssuePolicy.read("true","ALL,FIRST","3").valid()).isFalse();
        assertThat(FreeIssuePolicy.read("true","","3").freeIssueGroups()).containsExactly("ALL");
    }
    @Test void 입력목록을_정렬하거나_수정하지않으며_중복식별자를_거절한다() {
        var input=new ArrayList<>(rows);
        FreeIssuePolicy.read("true","FIRST","1").openIssueIds(input,true);
        assertThat(input).containsExactlyElementsOf(rows);
        assertThatThrownBy(()->FreeIssuePolicy.read(null,null,null).openIssueIds(List.of(rows.get(0),rows.get(0)),true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
