package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import kr.terre.domain.assessment.model.ActionRecommendations.Candidate;
import kr.terre.domain.assessment.model.ActionRecommendations.Group;
import kr.terre.domain.assessment.model.ActionRecommendations.Issue;
import kr.terre.domain.assessment.model.ActionRecommendations.Recommendation;
import org.junit.jupiter.api.Test;

class ActionRecommendationsTest {
    @Test
    void 이슈_순서를_지키며_이슈안에서_효과_난이도_코드순으로_정하고_같은활동은_한번만_남긴다() {
        var issues = List.of(issue("I1", "FIRST"), issue("I2", "CHECK"));
        var candidates = List.of(candidate("A3", "I2", "낮음", "높음"),
                candidate("A2", "I1", "높음", "높음"), candidate("A1", "I1", "낮음", "높음"),
                candidate("A4", "I1", "낮음", "보통"), candidate("A1", "I2", "낮음", "높음"));

        var result = ActionRecommendations.rank(issues, candidates);

        assertThat(result).extracting(Recommendation::activityCode).containsExactly("A1", "A2", "A4", "A3");
        assertThat(result).extracting(Recommendation::issueCode).containsExactly("I1", "I1", "I1", "I2");
        assertThat(result).extracting(Recommendation::rank).containsExactly(1, 2, 3, 4);
        assertThat(result.get(0).issueName()).isEqualTo("I1 당시 이름");
        assertThat(result.get(0).fitScore()).isEqualByComparingTo("0.25");
    }

    @Test
    void 산정불가_해당없음_미상그룹과_이슈없는후보는_추천하지_않는다() {
        var issues = List.of(issue("I1", "INCALCULABLE"), issue("I2", "NOT_RELEVANT"),
                issue("I3", null), issue("I4", "REFERENCE"));
        var result = ActionRecommendations.rank(issues, List.of(candidate("A1", "I1", "낮음", "높음"),
                candidate("A2", "I2", "낮음", "높음"), candidate("A3", "I3", "낮음", "높음"),
                candidate("A4", "I4", "보통", "보통"), candidate("A5", "없는이슈", "낮음", "높음")));
        assertThat(result).extracting(Recommendation::activityCode).containsExactly("A4");
        assertThat(result.get(0).rank()).isOne();
    }

    @Test
    void 척도는_공백을_제외하고_알수없는값은_영이며_추천순위의_미상난이도도_원본처럼_영이다() {
        assertThat(ActionRecommendations.scale(" 높음 ")).isEqualTo(3);
        assertThat(ActionRecommendations.scale("보통")).isEqualTo(2);
        assertThat(ActionRecommendations.scale("낮음")).isOne();
        for (String unknown : new String[]{null, "", "확인필요"}) {
            assertThat(ActionRecommendations.scale(unknown)).isZero();
        }
        var result = ActionRecommendations.rank(List.of(issue("I1", "FIRST")), List.of(
                candidate("A2", "I1", "낮음", "높음"), candidate("A1", "I1", null, "높음"),
                candidate("A4", "I1", "낮음", null), candidate("A3", "I1", "낮음", "미상")));
        assertThat(result).extracting(Recommendation::activityCode).containsExactly("A1", "A2", "A3", "A4");
    }

    @Test
    void 같은이슈와_같은활동그룹을_묶고_속성_활동순서_완화위계를_보존한다() {
        var rows = List.of(row("A1", "I1", "CHECK", "복원", "복원", "높음", "높음"),
                row("A2", "I1", "CHECK", "복원", "복원", "보통", "보통"),
                row("A3", "I1", "CHECK", "복원", "저감", null, null));
        Group group = ActionRecommendations.groups(rows).get(0);
        assertThat(group.code()).isEqualTo("복원");
        assertThat(group.name()).isEqualTo("복원");
        assertThat(group.effect()).isEqualTo("높음");
        assertThat(group.difficulty()).isEqualTo("보통");
        assertThat(group.steps()).containsExactly("복원", "저감");
        assertThat(group.activities()).extracting(ActionRecommendations.Activity::code).containsExactly("A1", "A2", "A3");
        assertThat(group.activities().get(0).description()).isEqualTo("A1 당시 설명");
        assertThat(group.activities().get(0).execAvailable()).isEqualTo("상담 후 확인");
    }

    @Test
    void 구분문자와_같은그룹명이_있어도_다른이슈가_합쳐지지_않는다() {
        var groups = ActionRecommendations.groups(List.of(
                row("A1", "I|1", "FIRST", "복원", null, "낮음", "높음"),
                row("A2", "I", "CHECK", "1|복원", null, "낮음", "높음"),
                row("A3", "I2", "REFERENCE", "복원", null, "보통", "보통")));
        assertThat(groups).hasSize(3).extracting(Group::issueCode).containsExactly("I|1", "I", "I2");
    }

    @Test
    void 모든_속성이_누락되어도_예외없이_null을_보존하며_미상난이도보다_알려진값을_먼저_선택한다() {
        Group empty = ActionRecommendations.groups(List.of(row("A1", "I1", "FIRST", "복원", null, null, null))).get(0);
        assertThat(empty.effect()).isNull();
        assertThat(empty.difficulty()).isNull();
        assertThat(empty.steps()).isEmpty();
        Group known = ActionRecommendations.groups(List.of(
                row("A1", "I1", "FIRST", "복원", null, "미상", "미상"),
                row("A2", "I1", "FIRST", "복원", null, "높음", "낮음"))).get(0);
        assertThat(known.effect()).isEqualTo("낮음");
        assertThat(known.difficulty()).isEqualTo("높음");
    }

    @Test
    void 조회정렬은_그룹단위이며_동률은_저장순서이고_입력은_바꾸지_않는다() {
        var groups = new ArrayList<>(ActionRecommendations.groups(List.of(
                row("A1", "I1", "CHECK", "가", null, "보통", "높음"),
                row("A2", "I2", "CHECK", "나", null, "보통", "높음"),
                row("A3", "I3", "FIRST", "다", null, "낮음", "보통"),
                row("A4", "I4", "REFERENCE", "라", null, null, null))));
        var original = List.copyOf(groups);
        assertThat(ActionRecommendations.sorted(groups, "priority")).extracting(Group::code).containsExactly("다", "가", "나", "라");
        assertThat(ActionRecommendations.sorted(groups, "effect")).extracting(Group::code).containsExactly("가", "나", "다", "라");
        assertThat(ActionRecommendations.sorted(groups, "difficulty")).extracting(Group::code).containsExactly("다", "가", "나", "라");
        assertThat(groups).containsExactlyElementsOf(original);
    }

    @Test
    void 빈목록과_원본입력_및_반환목록의_불변성을_지킨다() {
        assertThat(ActionRecommendations.rank(List.of(), List.of())).isEmpty();
        assertThat(ActionRecommendations.groups(List.of())).isEmpty();
        assertThat(ActionRecommendations.sorted(List.of(), "priority")).isEmpty();
        var issues = new ArrayList<>(List.of(issue("I1", "FIRST")));
        var candidates = new ArrayList<>(List.of(candidate("A2", "I1", "높음", "보통"), candidate("A1", "I1", "낮음", "높음")));
        var before = List.copyOf(candidates);
        var ranked = ActionRecommendations.rank(issues, candidates);
        assertThat(candidates).containsExactlyElementsOf(before);
        assertThat(issues).containsExactly(issue("I1", "FIRST"));
        assertThatThrownBy(() -> ranked.clear()).isInstanceOf(UnsupportedOperationException.class);
        var groups = ActionRecommendations.groups(ranked);
        assertThatThrownBy(() -> groups.get(0).activities().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> groups.get(0).steps().add("회피")).isInstanceOf(UnsupportedOperationException.class);
    }

    private static Issue issue(String code, String group) {
        return new Issue(code, code + " 당시 이름", group, group == null ? null : group + " 당시 이름");
    }
    private static Candidate candidate(String code, String issue, String difficulty, String effect) {
        return new Candidate(code, issue, code + " 활동", "복원", "저감", difficulty, effect,
                "하천", code + " 당시 설명", "상담 후 확인", new BigDecimal("0.25"));
    }
    private static Recommendation row(String code, String issue, String issueGroup, String group, String step, String difficulty, String effect) {
        return new Recommendation(code, issue, issue + " 당시 이름", issueGroup, issueGroup + " 당시 이름",
                code + " 당시 활동", group, step, difficulty, effect, "하천", code + " 당시 설명", "상담 후 확인", 1, null);
    }
}
