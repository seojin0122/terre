package kr.terre.domain.reference.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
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
		assertThat(match.isics()).containsExactlyElementsOf(candidates);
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
		var missing = match(List.of());
		assertThat(missing.mappingStatus()).isEqualTo(IndustryMappingStatus.UNMAPPED);
		assertThat(missing.mappedCode()).isNull();
		assertThat(missing.requiresActivityDetail()).isFalse();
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
		Isic candidate = new Isic("0100", "합성 후보", 5);
		var match = match(List.of(candidate, candidate, candidate));
		assertThat(match.isics()).containsExactly(candidate);
		assertThat(match.mappingStatus()).isEqualTo(IndustryMappingStatus.AUTO_MAPPED);
		assertThat(match.mappedCode()).isEqualTo("0100");
	}

	@Test
	void 같은_코드의_이름이나_차수가_다르면_임의로_하나를_선택하지_않는다() {
		assertThatThrownBy(() -> match(List.of(new Isic("0100", "합성 가", 5), new Isic("0100", "합성 나", 5))))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> match(List.of(new Isic("0100", "합성", 4), new Isic("0100", "합성", 5))))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 원본_목록을_변경해도_후보와_판정은_바뀌지_않는다() {
		var original = new ArrayList<>(candidates(3));
		var match = match(original);
		original.clear();
		assertThat(match.isics()).hasSize(3);
		assertThatThrownBy(() -> match.isics().clear()).isInstanceOf(UnsupportedOperationException.class);
		assertThat(match.mappedCode()).isNull();
	}

	@Test
	void 단일과_복수_사이_변경에서_이전_자동_코드를_승계하지_않는다() {
		var single = match(candidates(1));
		var multiple = match(candidates(3));
		var nextSingle = match(List.of(new Isic("0110", "합성 새 후보", 5)));
		assertThat(single.mappedCode()).isEqualTo("0100");
		assertThat(multiple.mappedCode()).isNull();
		assertThat(nextSingle.mappedCode()).isEqualTo("0110");
	}

	private static IndustryMatch match(List<Isic> candidates) {
		return new IndustryMatch("00123", "합성 업종", candidates, 2, null);
	}

	private static List<Isic> candidates(int size) {
		return IntStream.range(100, 100 + size).mapToObj(i -> new Isic("%04d".formatted(i), "합성 후보 " + i, 5)).toList();
	}
}
