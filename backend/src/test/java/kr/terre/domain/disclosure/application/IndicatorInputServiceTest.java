package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.List;
import kr.terre.domain.disclosure.application.IndicatorInputService.ActiveIndicator;
import kr.terre.domain.disclosure.application.IndicatorInputService.ActiveIndicatorByRule;
import kr.terre.domain.disclosure.model.IndicatorRepository;
import kr.terre.domain.disclosure.model.IndicatorRuleRow;
import kr.terre.domain.disclosure.model.IndicatorSummary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IndicatorInputServiceTest {

	// 공시 지표 읽기 포트를 가짜(mock)로 대체한다.
	@Mock
	IndicatorRepository indicatorRepository;

	@Test
	void 공시_기준_코드로_지금_쓰는_지표_전체를_저장소가_준_순서_그대로_공개_값으로_돌려준다() {
		// 준비(Given): "TNFD" 기준에 속한, 지금 쓰는 지표 두 건(대조표 순서)
		List<IndicatorSummary> summaries = List.of(
				new IndicatorSummary(1L, "TNFD", "GOV-1", "이사회 감독", "거버넌스", "corp", "CORP_INPUT",
						"이사회가 자연 관련 위험을 감독하는 절차를 설명하라", "GOV-1", "이사회 감독", null, "text", false),
				new IndicatorSummary(2L, "TNFD", "STR-1", "전략 통합", "전략", "diag", "OBTAINABLE",
						"전략에 자연 관련 위험을 통합한 방식을 설명하라", "STR-1", "전략 통합", "A", null, true));
		// 준비(Given): 가짜 저장소가 "TNFD" 로 물으면 위 두 건을 돌려주게 한다
		when(indicatorRepository.findAllActiveByFramework("TNFD")).thenReturn(summaries);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트로 만든다
		IndicatorInputService service = new IndicatorInputService(indicatorRepository);

		// 실행(When): "TNFD" 기준의 지금 쓰는 지표 전체를 조회한다
		List<ActiveIndicator> result = service.listActive("TNFD");

		// 검증(Then): 저장소가 준 값을 그대로(순서까지) 공개 값(ActiveIndicator)으로 옮겨 돌려줘야 한다
		assertThat(result).containsExactly(
				new ActiveIndicator(1L, "TNFD", "GOV-1", "이사회 감독", "거버넌스", "corp", "CORP_INPUT",
						"이사회가 자연 관련 위험을 감독하는 절차를 설명하라", "GOV-1", "이사회 감독", null, "text", false),
				new ActiveIndicator(2L, "TNFD", "STR-1", "전략 통합", "전략", "diag", "OBTAINABLE",
						"전략에 자연 관련 위험을 통합한 방식을 설명하라", "STR-1", "전략 통합", "A", null, true));
	}

	@Test
	void 채우는_방법으로_지금_쓰는_지표_전체를_저장소가_준_순서_그대로_공개_값으로_돌려준다() {
		// 준비(Given): "diag" 로 채우는, 지금 쓰는 지표 두 건
		List<IndicatorRuleRow> rows = List.of(new IndicatorRuleRow(5L, "OBTAINABLE"),
				new IndicatorRuleRow(8L, "SECURED"));
		when(indicatorRepository.findAllActiveByRule("diag")).thenReturn(rows);
		IndicatorInputService service = new IndicatorInputService(indicatorRepository);

		// 실행(When): "diag" 로 채우는 지금 쓰는 지표 전체를 조회한다
		List<ActiveIndicatorByRule> result = service.listActiveByRule("diag");

		// 검증(Then): 저장소가 준 값을 그대로(순서까지) 공개 값으로 옮겨 돌려줘야 한다
		assertThat(result).containsExactly(new ActiveIndicatorByRule(5L, "OBTAINABLE"),
				new ActiveIndicatorByRule(8L, "SECURED"));
	}

	@Test
	void 활동_준비에_필요한_원본_자료경로와_구현범위를_그대로_공개한다() {
		when(indicatorRepository.findAllActiveByFramework("TNFD")).thenReturn(List.of(
				new IndicatorSummary(1L, "TNFD", "S-D", "위치 근거", "전략", "map", "SECURED", "위치 확인",
						"S-D", "위치 근거", "L", "map", false, "Terre 위치 분석", "MVP · 지도")));

		ActiveIndicator row = new IndicatorInputService(indicatorRepository).listActive("TNFD").get(0);

		assertThat(row.evidenceRule()).isEqualTo("map");
		assertThat(row.supplyChannel()).isEqualTo("Terre 위치 분석");
		assertThat(row.mvpScope()).isEqualTo("MVP · 지도");
		assertThat(row.siteScoped()).isFalse();
	}

	@Test
	void 지표_분류가_비어_있으면_채우는_방법의_기본_분류를_공개한다() {
		List<IndicatorSummary> rows = List.of(
				new IndicatorSummary(1L, "TNFD", "M", "지도", null, "map", null, null, null, null, null, null, false),
				new IndicatorSummary(2L, "TNFD", "D", "진단", null, "diag", null, null, null, null, null, null, false),
				new IndicatorSummary(3L, "TNFD", "C", "기업", null, "corp", null, null, null, null, null, null, false),
				new IndicatorSummary(4L, "TNFD", "S", "사업장", null, "site", null, null, null, null, null, null, false),
				new IndicatorSummary(5L, "TNFD", "P", "명시값", null, "diag", "OBTAINABLE", null, null, null, null, null, false));
		when(indicatorRepository.findAllActiveByFramework("TNFD")).thenReturn(rows);
		when(indicatorRepository.findAllActiveByRule("diag"))
				.thenReturn(List.of(new IndicatorRuleRow(2L, null), new IndicatorRuleRow(5L, "OBTAINABLE")));
		IndicatorInputService service = new IndicatorInputService(indicatorRepository);

		assertThat(service.listActive("TNFD")).extracting(ActiveIndicator::evidenceClass)
				.containsExactly("SECURED", "SECURED", "CORP_INPUT", "OBTAINABLE", "OBTAINABLE");
		assertThat(service.listActiveByRule("diag")).extracting(ActiveIndicatorByRule::evidenceClass)
				.containsExactly("SECURED", "OBTAINABLE");
	}
}
