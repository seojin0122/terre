package kr.terre.domain.site.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kr.terre.domain.site.model.IndustryIsic;
import org.junit.jupiter.api.Test;

class IsicTextTest {

	@Test
	void 국제_업종이_여러_개면_코드끼리_이름끼리_같은_순서로_쉼표로_잇고_복수_업종이다() {
		// 준비(Given): 국제 업종 두 개(3510, 3520)
		List<IndustryIsic> isics = List.of(new IndustryIsic("3510", "전기 발전"), new IndustryIsic("3520", "가스 제조"));

		// 실행(When) · 검증(Then): 업종 검색 응답과 같은 형식이다
		assertThat(IsicText.codes(isics)).isEqualTo("3510, 3520");
		assertThat(IsicText.names(isics)).isEqualTo("전기 발전, 가스 제조");
		assertThat(IsicText.multi(isics)).isTrue();
	}

	@Test
	void 국제_업종이_하나뿐이면_그대로이고_복수_업종이_아니다() {
		List<IndustryIsic> isics = List.of(new IndustryIsic("1010", "육류 가공"));

		assertThat(IsicText.codes(isics)).isEqualTo("1010");
		assertThat(IsicText.names(isics)).isEqualTo("육류 가공");
		assertThat(IsicText.multi(isics)).isFalse();
	}

	@Test
	void 연결된_국제_업종이_없으면_코드와_이름은_null이고_복수_업종이_아니다() {
		// 빈 문자열이 아니라 null (프런트가 "없음"을 null 로 구분한다)
		assertThat(IsicText.codes(List.of())).isNull();
		assertThat(IsicText.names(List.of())).isNull();
		assertThat(IsicText.multi(List.of())).isFalse();
	}
}
