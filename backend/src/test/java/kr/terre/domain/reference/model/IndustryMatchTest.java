package kr.terre.domain.reference.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import kr.terre.domain.reference.model.IndustryMapping.Candidate;
import kr.terre.domain.reference.model.IndustryMapping.Provenance;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IndustryMatchTest {
    @ParameterizedTest
    @ValueSource(ints = {2, 3, 19})
    void 복수_후보는_전부_보존하고_첫번째나_최소_코드로_확정하지_않는다(int size) {
        var candidates = candidates(size);
        var match = match(candidates);
        assertThat(match.industryMapping().candidates()).containsExactlyElementsOf(candidates);
        assertThat(match.mappingStatus()).isEqualTo(IndustryMappingStatus.REQUIRES_ACTIVITY_DETAIL);
        assertThat(match.requiresActivityDetail()).isTrue();
        assertThat(match.mappedCode()).isNull();
        assertThat(match.isicRevision()).isEqualTo(5);
    }

    @Test
    void 후보_하나만_자동_연결하고_자료가_없으면_미연결이다() {
        var single = match(candidates(1));
        assertThat(single.mappingStatus()).isEqualTo(IndustryMappingStatus.AUTO_MAPPED);
        assertThat(single.mappedCode()).isEqualTo("0100");
        assertThat(single.requiresActivityDetail()).isFalse();
        var missing = new IndustryMatch("00123", "합성 업종", List.of(), null, null);
        assertThat(missing.mappingStatus()).isEqualTo(IndustryMappingStatus.UNMAPPED);
        assertThat(missing.mappedCode()).isNull();
        assertThat(missing.industryMapping()).isNull();
        assertThat(missing.isicRevision()).isNull();
    }

    @Test
    void 입력_순서를_바꾸어도_후보_집합과_미확정_상태는_같다() {
        var forward = candidates(19);
        var backward = new ArrayList<>(forward);
        Collections.reverse(backward);
        assertThat(match(forward)).isEqualTo(match(backward));
        assertThat(match(backward).mappedCode()).isNull();
    }

    @Test
    void 동일_후보가_반복되어도_복수_후보로_잘못_판정하지_않는다() {
        var candidate = new Candidate("0100", "합성 후보");
        var match = match(List.of(candidate, candidate, candidate));
        assertThat(match.industryMapping().candidates()).containsExactly(candidate);
        assertThat(match.mappedCode()).isEqualTo("0100");
    }

    @Test
    void 같은_코드의_이름이_다르거나_압력_근거에_새_차수를_섞으면_거절한다() {
        assertThatThrownBy(() -> match(List.of(new Candidate("0100", "가"), new Candidate("0100", "나"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IndustryMatch("00123", "합성 업종", List.of(new Isic("0100", "후보", 5)), null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 원본_목록을_변경해도_후보와_판정은_바뀌지_않는다() {
        var original = new ArrayList<>(candidates(3));
        var match = match(original);
        original.clear();
        assertThat(match.industryMapping().candidates()).hasSize(3);
        assertThatThrownBy(() -> match.industryMapping().candidates().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(match.mappedCode()).isNull();
    }

    @Test
    void 단일과_복수_사이_변경에서_이전_자동_코드를_승계하지_않는다() {
        assertThat(match(candidates(1)).mappedCode()).isEqualTo("0100");
        assertThat(match(candidates(3)).mappedCode()).isNull();
        assertThat(match(List.of(new Candidate("0110", "합성 새 후보"))).mappedCode()).isEqualTo("0110");
    }

    @Test
    void 압력_근거의_복수_여부와_현재_후보_판정은_서로_독립적이다() {
        var pressure = List.of(new Isic("0111", "기존 가"), new Isic("0112", "기존 나"));
        var match = new IndustryMatch("00123", "합성 업종", pressure, 2, null, match(candidates(1)).industryMapping());
        assertThat(match.isics()).containsExactlyElementsOf(pressure);
        assertThat(match.mappingStatus()).isEqualTo(IndustryMappingStatus.AUTO_MAPPED);
        assertThat(match.mappedCode()).isEqualTo("0100");
        var legacyOnly = new IndustryMatch("00123", "합성 업종", pressure, 2, null);
        assertThat(legacyOnly.industryMapping()).isNull();
        assertThat(legacyOnly.mappingStatus()).isEqualTo(IndustryMappingStatus.UNMAPPED);
    }

    @Test
    void 자료가_적용됐지만_해당_업종_후보가_없으면_출처와_미연결_상태를_함께_유지한다() {
        var missing = match(List.of());
        assertThat(missing.mappingStatus()).isEqualTo(IndustryMappingStatus.UNMAPPED);
        assertThat(missing.industryMapping().provenance().versionId()).isEqualTo(7);
        assertThat(missing.isicRevision()).isEqualTo(5);
    }

    private static IndustryMatch match(List<Candidate> candidates) {
        return new IndustryMatch("00123", "합성 업종", List.of(), 2, null,
                new IndustryMapping(candidates, new Provenance(7, "합성 자료", "a".repeat(64), Map.of("isic", "ISIC Rev.5"))));
    }

    private static List<Candidate> candidates(int size) {
        return IntStream.range(100, 100 + size).mapToObj(i -> new Candidate("%04d".formatted(i), "합성 후보 " + i)).toList();
    }
}
