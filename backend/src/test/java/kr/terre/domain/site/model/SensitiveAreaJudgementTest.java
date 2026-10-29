package kr.terre.domain.site.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kr.terre.domain.site.model.SensitiveAreaJudgement.Candidate;
import kr.terre.domain.site.model.SensitiveAreaJudgement.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 공간 조회 이후의 민감지역 판정 규칙만 Spring · DB 없이 확인한다. */
class SensitiveAreaJudgementTest {

    @Test
    void 내부_민감지역은_먼저_나온_근접_후보보다_우선한다() {
        // 준비(Given): 첫 후보는 근접하지만 두 번째 후보는 실제 내부이므로 내부 후보를 선택해야 한다.
        Candidate nearby = new Candidate(1, "WETLAND", "습지보호지역", "가상 근접 습지", 100, false);
        // 준비(Given): 내부 여부는 공간 조회가 알려 준 true 값을 사용한다.
        Candidate inside = new Candidate(2, "PARK", "국립공원", "가상 내부 공원", 0, true);

        // 실행(When): 사용한 판정 반경 5,000m와 후보 목록으로 판정한다.
        SensitiveAreaJudgement result = SensitiveAreaJudgement.judge(true, 5000, List.of(nearby, inside));

        // 검증(Then): 가까운 후보가 먼저 있어도 내부 상태가 우선이어야 한다.
        assertThat(result.status()).isEqualTo(Status.INSIDE);
        // 검증(Then): 거리 · 유형은 임의로 만들지 않고 선택한 내부 후보에 담긴 값을 유지해야 한다.
        assertThat(result.area()).isEqualTo(inside);
        // 검증(Then): 화면에 사용할 반경은 실제 판정에 전달한 5,000m여야 한다.
        assertThat(result.radiusM()).isEqualTo(5000);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 근접_민감지역은_입력_순서에_관계없이_가장_가까운_후보를_고른다(boolean nearestFirst) {
        // 준비(Given): 두 후보 모두 판정 반경 안이지만 200m인 후보가 더 가깝다.
        Candidate nearest = new Candidate(1, "WETLAND", "습지보호지역", "가상 가까운 습지", 200, false);
        // 준비(Given): 더 먼 후보를 먼저 넣더라도 이 후보가 선택되면 안 된다.
        Candidate farther = new Candidate(2, "PARK", "국립공원", "가상 먼 공원", 3000, false);
        // 준비(Given): 같은 두 후보의 순서를 바꿔 정렬된 입력에만 의존하지 않는지 확인한다.
        List<Candidate> candidates = nearestFirst ? List.of(nearest, farther) : List.of(farther, nearest);

        // 실행(When): 내부 후보가 없는 목록을 5,000m 반경으로 판정한다.
        SensitiveAreaJudgement result = SensitiveAreaJudgement.judge(true, 5000, candidates);

        // 검증(Then): 내부는 아니지만 반경 안이므로 근접 상태여야 한다.
        assertThat(result.status()).isEqualTo(Status.NEAR);
        // 검증(Then): 입력 순서와 무관하게 거리 200m인 후보가 선택되어야 한다.
        assertThat(result.area()).isEqualTo(nearest);
    }

    @Test
    void 거리가_판정_반경과_같으면_근접에_포함한다() {
        // 준비(Given): 거리가 판정 반경과 정확히 같은 5,000m인 후보를 준비한다.
        Candidate boundary = new Candidate(1, "PARK", "국립공원", "가상 경계 공원", 5000, false);

        // 실행(When): 경계값을 포함하는 근접 판정을 요청한다.
        SensitiveAreaJudgement result = SensitiveAreaJudgement.judge(true, 5000, List.of(boundary));

        // 검증(Then): 판정 반경 이하이므로 경계값도 근접이어야 한다.
        assertThat(result.status()).isEqualTo(Status.NEAR);
        // 검증(Then): 거리와 유형을 표시할 수 있도록 경계 후보가 유지되어야 한다.
        assertThat(result.area()).isEqualTo(boundary);
    }

    @Test
    void 거리가_영이어도_내부_표시가_거짓이면_근접으로_판정한다() {
        // 준비(Given): 거리만 0이고 내부 판정은 false인 경계 접촉 후보를 준비한다.
        Candidate touching = new Candidate(1, "PARK", "국립공원", "가상 접촉 공원", 0, false);

        // 실행(When): 거리 대신 명시적인 내부 여부를 사용해 판정한다.
        SensitiveAreaJudgement result = SensitiveAreaJudgement.judge(true, 5000, List.of(touching));

        // 검증(Then): 거리 0을 내부로 추정하지 않고 반경 안 근접으로 분류해야 한다.
        assertThat(result.status()).isEqualTo(Status.NEAR);
        // 검증(Then): 원래 후보의 내부 여부와 거리 정보가 바뀌면 안 된다.
        assertThat(result.area()).isEqualTo(touching);
    }

    @Test
    void 자료는_있지만_모든_후보가_반경_밖이면_해당_없음이다() {
        // 준비(Given): 자료는 있지만 가장 가까운 후보도 판정 반경보다 1m 멀다.
        Candidate outside = new Candidate(1, "PARK", "국립공원", "가상 반경 밖 공원", 5001, false);

        // 실행(When): 5,000m 안에 해당하는 민감지역을 찾는다.
        SensitiveAreaJudgement result = SensitiveAreaJudgement.judge(true, 5000, List.of(outside));

        // 검증(Then): 자료가 있는 상태에서 반경 안 후보가 없으므로 해당 없음이어야 한다.
        assertThat(result.status()).isEqualTo(Status.OUTSIDE);
        // 검증(Then): 반경 밖 후보를 판정 대상처럼 돌려주면 안 된다.
        assertThat(result.area()).isNull();
    }

    @Test
    void 자료는_있지만_후보가_없으면_데이터_없음과_구분한다() {
        // 준비(Given): 판정 자료는 존재하고 반경 안 후보 목록만 비어 있다.
        List<Candidate> candidates = List.of();

        // 실행(When): 자료 존재 여부와 빈 후보 목록을 함께 전달한다.
        SensitiveAreaJudgement result = SensitiveAreaJudgement.judge(true, 5000, candidates);

        // 검증(Then): 후보가 없다는 이유만으로 자료 없음으로 바꾸면 안 된다.
        assertThat(result.status()).isEqualTo(Status.OUTSIDE);
        // 검증(Then): 존재하지 않는 지역이나 거리 0을 만들어 내면 안 된다.
        assertThat(result.area()).isNull();
    }

    @Test
    void 판정_자료가_없으면_대상과_거리를_만들지_않는다() {
        // 준비(Given): 판정 자료가 없어 후보 목록도 비어 있다.
        List<Candidate> candidates = List.of();

        // 실행(When): 자료가 없다는 상태를 명시해서 전달한다.
        SensitiveAreaJudgement result = SensitiveAreaJudgement.judge(false, 5000, candidates);

        // 검증(Then): 해당 없음이나 안전함 대신 데이터 없음이어야 한다.
        assertThat(result.status()).isEqualTo(Status.NO_DATA);
        // 검증(Then): 자료가 없는데 지역 · 유형 · 거리 0을 꾸며 내지 않아야 한다.
        assertThat(result.area()).isNull();
        // 검증(Then): 실제 전달받은 판정 반경은 자료 유무와 별개로 유지해야 한다.
        assertThat(result.radiusM()).isEqualTo(5000);
    }

    @Test
    void 자료가_없다는_상태는_남아_있는_내부_후보보다_우선한다() {
        // 준비(Given): 자료 없음과 함께 이전 조회의 내부 후보가 남아 있는 상황을 준비한다.
        Candidate stale = new Candidate(1, "PARK", "국립공원", "가상 이전 공원", 0, true);

        // 실행(When): 자료를 사용할 수 없다는 상태로 판정한다.
        SensitiveAreaJudgement result = SensitiveAreaJudgement.judge(false, 5000, List.of(stale));

        // 검증(Then): 사용할 자료가 없으면 남은 후보를 근거로 내부라고 판정하면 안 된다.
        assertThat(result.status()).isEqualTo(Status.NO_DATA);
        // 검증(Then): 사용할 수 없는 후보의 거리 · 유형이 결과에 남으면 안 된다.
        assertThat(result.area()).isNull();
    }
}
