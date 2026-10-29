package kr.terre.domain.reference.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.reference.model.IndustryMapping;
import kr.terre.domain.reference.model.IndustryMatch;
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
	void 검색어가_비어_있으면_저장소를_부르지_않고_빈_목록을_돌려준다() {
		// 실행(When): 빈 문자열, 공백뿐, null 세 가지
		List<IndustryMatch> empty = service.search("");
		List<IndustryMatch> blank = service.search("   ");
		List<IndustryMatch> none = service.search(null);

		// 검증(Then): 모두 빈 목록이고 저장소에는 묻지 않는다
		assertThat(empty).isEmpty();
		assertThat(blank).isEmpty();
		assertThat(none).isEmpty();
		verify(industries, never()).search(anyString(), anyInt());
	}

	@Test
	void 검색어_앞뒤_공백은_지우고_최대_30개만_저장소에_요청해_찾은_업종을_그대로_돌려준다() {
		// 준비(Given): 앞뒤 공백을 지운 "발전" 으로 찾으면 업종 한 건이 나온다
		IndustryMatch found = new IndustryMatch("35111", "발전업", List.of(), null, null);
		given(industries.search("발전", 30)).willReturn(List.of(found));

		// 실행(When): 앞뒤에 공백이 붙은 검색어
		List<IndustryMatch> result = service.search("  발전 ");

		// 검증(Then): 공백 없는 검색어와 한도 30 으로 저장소에 물었고, 찾은 업종을 그대로 돌려준다
		assertThat(result).containsExactly(found);
		verify(industries).search("발전", 30);
	}

	@Test
	void 단건_조회도_저장한_KSIC의_후보_전체를_그대로_돌려준다() {
		var found = new IndustryMatch("00123", "합성 업종", List.of(new IndustryMatch.Isic("0111", "기존 근거")), null, null,
				new IndustryMapping(List.of(new IndustryMapping.Candidate("0100", "합성 가"), new IndustryMapping.Candidate("0101", "합성 나")),
						new IndustryMapping.Provenance(7, "합성 자료", "a".repeat(64), Map.of("isic", "ISIC Rev.5"))));
		given(industries.findByCode("00123")).willReturn(Optional.of(found));
		assertThat(service.findByCode(" 00123 ")).contains(found);
		assertThat(service.findByCode(" 00123 ").orElseThrow().mappedCode()).isNull();
	}

	@Test
	void 단건_조회_코드가_비면_저장소를_호출하지_않는다() {
		assertThat(service.findByCode(null)).isEmpty();
		assertThat(service.findByCode(" ")).isEmpty();
		verify(industries, never()).findByCode(anyString());
	}
}
