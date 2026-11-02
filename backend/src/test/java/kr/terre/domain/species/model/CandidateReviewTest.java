package kr.terre.domain.species.model;

import static org.assertj.core.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CandidateReviewTest {
    @Test void 중복_번호는_입력_순서로_한번만_남기고_메모를_다듬는다() {
        var review = new CandidateReview(List.of(3L, 1L, 3L, 2L), CandidateStatus.KEEP, "  검토 완료  ");
        assertThat(review.ids()).containsExactly(3L, 1L, 2L);
        assertThat(review.comment()).isEqualTo("검토 완료");
        assertThatThrownBy(() -> review.ids().add(4L)).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest @MethodSource("badIds")
    void 비어있거나_잘못된_후보번호와_처리상한_초과를_거절한다(List<Long> ids) {
        assertThatIllegalArgumentException().isThrownBy(() -> new CandidateReview(ids, CandidateStatus.KEEP, null));
    }
    static Stream<List<Long>> badIds() {
        return Stream.of(null, List.of(), List.of(0L), List.of(-1L), Arrays.asList(1L, null),
                LongStream.rangeClosed(1, 1001).boxed().toList());
    }

    @ParameterizedTest @EnumSource(value=CandidateStatus.class, names={"NEED_MORE", "EXCLUDED"})
    void 추가근거필요와_제외는_공백_이유를_거절한다(CandidateStatus status) {
        assertThatIllegalArgumentException().isThrownBy(() -> new CandidateReview(List.of(1L), status, " \t\n"));
    }

    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={" \t\n"})
    void 승인과_미검토의_빈_메모는_null이다(String comment) {
        assertThat(new CandidateReview(List.of(1L), CandidateStatus.KEEP, comment).comment()).isNull();
        assertThat(new CandidateReview(List.of(1L), CandidateStatus.UNREVIEWED, comment).comment()).isNull();
    }

    @Test void 이유의_500자_경계와_NUL을_검사한다() {
        assertThat(new CandidateReview(List.of(1L), CandidateStatus.NEED_MORE, "가".repeat(500)).comment()).hasSize(500);
        assertThatIllegalArgumentException().isThrownBy(() -> new CandidateReview(List.of(1L), CandidateStatus.KEEP, "가".repeat(501)));
        assertThatIllegalArgumentException().isThrownBy(() -> new CandidateReview(List.of(1L), CandidateStatus.KEEP, "a\0b"));
        assertThatIllegalArgumentException().isThrownBy(() -> new CandidateReview(List.of(1L), null, null));
    }
}
