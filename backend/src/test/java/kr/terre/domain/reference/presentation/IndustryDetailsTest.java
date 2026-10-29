package kr.terre.domain.reference.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
import org.junit.jupiter.api.Test;

class IndustryDetailsTest {

	@Test
	void 국제_업종이_여러_개_연결된_업종은_코드와_이름을_쉼표로_이어_복수_업종으로_표시한다() {
		// 준비(Given): 국제 업종 두 개(3510, 3520)가 연결된 업종
		IndustryMatch match = new IndustryMatch("35111", "발전업",
				List.of(new Isic("3510", "전기 발전"), new Isic("3520", "가스 제조")), 2, "select");

		// 실행(When)
		IndustryDetails response = IndustryDetails.from(match);

		// 검증(Then): 코드끼리, 이름끼리 같은 순서로 ", " 로 이어지고 multiIsic 은 true
		assertThat(response.code()).isEqualTo("35111");
		assertThat(response.name()).isEqualTo("발전업");
		assertThat(response.isicCodes()).isEqualTo("3510, 3520");
		assertThat(response.isicNames()).isEqualTo("전기 발전, 가스 제조");
		assertThat(response.multiIsic()).isTrue();
		assertThat(response.encoreRows()).isEqualTo(2);
		assertThat(response.energyMode()).isEqualTo("select");
		assertThat(response.candidates()).containsExactly(new IndustryDetails.Candidate("3510", "전기 발전"),
				new IndustryDetails.Candidate("3520", "가스 제조"));
		assertThat(response.mappingStatus().name()).isEqualTo("REQUIRES_ACTIVITY_DETAIL");
		assertThat(response.mappedCode()).isNull();
		assertThat(response.requiresActivityDetail()).isTrue();
		assertThat(response.isicRevision()).isEqualTo(4);
	}

	@Test
	void 국제_업종이_하나뿐이면_이어_붙이지_않고_복수_업종이_아니다() {
		// 준비(Given): 국제 업종이 하나(1011)만 연결된 업종
		IndustryMatch match = new IndustryMatch("10111", "도축업", List.of(new Isic("1011", "육류 가공")), 1, null);

		// 실행(When)
		IndustryDetails response = IndustryDetails.from(match);

		// 검증(Then): 하나의 코드와 이름 그대로, multiIsic 은 false
		assertThat(response.isicCodes()).isEqualTo("1011");
		assertThat(response.isicNames()).isEqualTo("육류 가공");
		assertThat(response.multiIsic()).isFalse();
		assertThat(response.encoreRows()).isEqualTo(1);
		assertThat(response.energyMode()).isNull();
		assertThat(response.mappingStatus().name()).isEqualTo("AUTO_MAPPED");
		assertThat(response.mappedCode()).isEqualTo("1011");
		assertThat(response.requiresActivityDetail()).isFalse();
	}

	@Test
	void 연결된_국제_업종이_없으면_국제_업종_코드와_이름은_null이다() {
		// 준비(Given): 국제 업종이 연결되지 않았고 기준 활동 수도 없는 업종
		IndustryMatch match = new IndustryMatch("72111", "연구업", List.of(), null, null);

		// 실행(When)
		IndustryDetails response = IndustryDetails.from(match);

		// 검증(Then): 빈 문자열이 아니라 null (프런트가 "없음"을 null 로 구분한다)
		assertThat(response.isicCodes()).isNull();
		assertThat(response.isicNames()).isNull();
		assertThat(response.multiIsic()).isFalse();
		assertThat(response.encoreRows()).isNull();
		assertThat(response.energyMode()).isNull();
		assertThat(response.candidates()).isEmpty();
		assertThat(response.mappingStatus().name()).isEqualTo("UNMAPPED");
		assertThat(response.mappedCode()).isNull();
		assertThat(response.isicRevision()).isNull();
	}

	@Test
	void 쉼표가_포함된_영문명도_구조화한_후보에서_원형대로_반환한다() {
		var response = IndustryDetails.from(new IndustryMatch("00123", "합성 업종",
				List.of(new Isic("0112", "Second, title", 5), new Isic("0111", "First, title", 5)), null, null));
		assertThat(response.candidates()).containsExactly(new IndustryDetails.Candidate("0111", "First, title"),
				new IndustryDetails.Candidate("0112", "Second, title"));
		assertThat(response.isicRevision()).isEqualTo(5);
		assertThat(response.mappedCode()).isNull();
	}
}
