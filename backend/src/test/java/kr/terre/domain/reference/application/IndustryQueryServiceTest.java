package kr.terre.domain.reference.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
import kr.terre.domain.reference.model.IndustryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IndustryQueryServiceTest {

	// 업종 저장소 포트를 가짜로 대체한다.
	@Mock
	IndustryRepository industries;

	// 위 가짜를 넣어 테스트 대상 서비스를 만든다.
	@InjectMocks
	IndustryQueryService service;

	@Test
	void 국제_업종이_여러_개_연결된_업종은_코드와_이름을_쉼표로_이어_복수_업종으로_표시한다() {
		// 준비(Given): 저장소가 국제 업종 두 개(3510, 3520)가 연결된 업종 한 건을 돌려준다
		given(industries.search("발전", 30)).willReturn(List.of(new IndustryMatch("35111", "발전업", List.of(
				new Isic("3510", "전기 발전"), new Isic("3520", "가스 제조")), 2, "select")));

		// 실행(When)
		List<IndustryHit> hits = service.search("발전");

		// 검증(Then): 코드끼리, 이름끼리 같은 순서로 ", " 로 이어지고 multiIsic 은 true
		assertThat(hits).containsExactly(new IndustryHit("35111", "발전업", "3510, 3520", "전기 발전, 가스 제조", true, 2, "select"));
	}

	@Test
	void 국제_업종이_하나뿐이면_이어_붙이지_않고_복수_업종이_아니다() {
		// 준비(Given): 국제 업종이 하나(1011)만 연결된 업종
		given(industries.search("도축", 30)).willReturn(List.of(new IndustryMatch("10111", "도축업",
				List.of(new Isic("1011", "육류 가공")), 1, null)));

		// 실행(When)
		List<IndustryHit> hits = service.search("도축");

		// 검증(Then): 하나의 코드와 이름 그대로, multiIsic 은 false
		assertThat(hits).containsExactly(new IndustryHit("10111", "도축업", "1011", "육류 가공", false, 1, null));
	}

	@Test
	void 연결된_국제_업종이_없으면_국제_업종_코드와_이름은_null이다() {
		// 준비(Given): 국제 업종이 연결되지 않았고 기준 활동 수도 없는 업종
		given(industries.search("연구", 30)).willReturn(List.of(new IndustryMatch("72111", "연구업", List.of(), null, null)));

		// 실행(When)
		List<IndustryHit> hits = service.search("연구");

		// 검증(Then): 빈 문자열이 아니라 null (프런트가 "없음"을 null 로 구분한다)
		assertThat(hits).containsExactly(new IndustryHit("72111", "연구업", null, null, false, null, null));
	}

	@Test
	void 검색어가_비어_있으면_저장소를_부르지_않고_빈_목록을_돌려준다() {
		// 실행(When): 빈 문자열, 공백뿐, null 세 가지
		List<IndustryHit> empty = service.search("");
		List<IndustryHit> blank = service.search("   ");
		List<IndustryHit> none = service.search(null);

		// 검증(Then): 모두 빈 목록이고 저장소에는 묻지 않는다
		assertThat(empty).isEmpty();
		assertThat(blank).isEmpty();
		assertThat(none).isEmpty();
		verify(industries, never()).search(anyString(), anyInt());
	}

	@Test
	void 검색어_앞뒤_공백은_지우고_최대_30개만_저장소에_요청한다() {
		// 준비(Given): 앞뒤 공백을 지운 "발전" 으로 찾으면 빈 결과
		given(industries.search("발전", 30)).willReturn(List.of());

		// 실행(When): 앞뒤에 공백이 붙은 검색어
		List<IndustryHit> hits = service.search("  발전 ");

		// 검증(Then): 공백 없는 검색어와 한도 30 으로 저장소에 물었다
		assertThat(hits).isEmpty();
		verify(industries).search("발전", 30);
	}
}
