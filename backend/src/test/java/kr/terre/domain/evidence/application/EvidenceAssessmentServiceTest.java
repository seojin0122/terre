package kr.terre.domain.evidence.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.math.BigDecimal;
import java.util.List;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.disclosure.application.IndicatorInputService.ActiveIndicatorByRule;
import kr.terre.domain.evidence.model.EvidenceAssessmentRepository;
import kr.terre.domain.evidence.model.GeneratedAssessmentEvidence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class EvidenceAssessmentServiceTest {

	@Mock IndicatorInputService indicatorInputService;
	@Mock EvidenceAssessmentRepository repository;

	private EvidenceAssessmentService.AssessmentFacts facts(BigDecimal area, boolean layer, String location) {
		return new EvidenceAssessmentService.AssessmentFacts("A공장", "제조업", location, 1200d, layer, false,
				area, "11000", 37.0, 127.0, 5000, List.of("기후 높음(H4)"), List.of("토지 이용"),
				List.of("수자원"), "대조표 v2");
	}

	@Test
	void 진단을_저장하면_map_diag_site의_실제_문장과_출처를_남긴다() {
		given(indicatorInputService.listActiveByRule("map")).willReturn(List.of(
				new ActiveIndicatorByRule(1L, "MAP-1", "위치 분석", "OBTAINABLE", null)));
		given(indicatorInputService.listActiveByRule("diag")).willReturn(List.of(
				new ActiveIndicatorByRule(2L, "DIAG-1", "확인 우선순위", null, null),
				new ActiveIndicatorByRule(3L, "DIAG-2", "진단 방법", null, null)));
		given(indicatorInputService.listActiveByRule("site")).willReturn(List.of(
				new ActiveIndicatorByRule(4L, "SITE-1", "사업장 면적", null, null)));
		EvidenceAssessmentService service = new EvidenceAssessmentService(indicatorInputService, repository);

		service.recordFromAssessment(3L, 9L, 100L, facts(new BigDecimal("2.5"), true, "HIGH"));

		var captor = ArgumentCaptor.forClass(GeneratedAssessmentEvidence.class);
		verify(repository, org.mockito.Mockito.times(4)).upsertAssessmentEvidence(
				org.mockito.ArgumentMatchers.eq(3L), org.mockito.ArgumentMatchers.eq(9L),
				org.mockito.ArgumentMatchers.eq(100L), captor.capture());
		assertThat(captor.getAllValues()).extracting(GeneratedAssessmentEvidence::indicatorId)
				.containsExactly(1L, 2L, 3L, 4L);
		assertThat(captor.getAllValues().get(0).valueText()).contains("위치 민감도 HIGH");
		assertThat(captor.getAllValues().get(0).sourceKind()).isEqualTo("MAP");
		assertThat(captor.getAllValues().get(1).valueText()).contains("토지 이용");
		assertThat(captor.getAllValues().get(2).valueText()).contains("대조표 v2");
		assertThat(captor.getAllValues().get(3).valueText()).contains("2.5 ha");
		assertThat(captor.getAllValues()).allSatisfy(e -> {
			assertThat(e.evidenceClass()).isEqualTo("SECURED");
			assertThat(e.verification()).isEqualTo("PREDICTED");
		});
	}

	@Test
	void 위치_자료와_면적이_없어지면_해당_자동_근거만_제거한다() {
		given(indicatorInputService.listActiveByRule("map")).willReturn(List.of(
				new ActiveIndicatorByRule(1L, "MAP-1", "위치 분석", null, null)));
		given(indicatorInputService.listActiveByRule("diag")).willReturn(List.of(
				new ActiveIndicatorByRule(2L, "DIAG-1", "진단 결과", null, null)));
		given(indicatorInputService.listActiveByRule("site")).willReturn(List.of(
				new ActiveIndicatorByRule(3L, "SITE-1", "사업장 면적", null, null)));
		EvidenceAssessmentService service = new EvidenceAssessmentService(indicatorInputService, repository);

		service.recordFromAssessment(3L, 9L, 101L, facts(null, false, "ND"));

		verify(repository).deleteAssessmentEvidence(3L, 9L, 1L);
		verify(repository).deleteAssessmentEvidence(3L, 9L, 3L);
		var captor = ArgumentCaptor.forClass(GeneratedAssessmentEvidence.class);
		verify(repository).upsertAssessmentEvidence(org.mockito.ArgumentMatchers.eq(3L),
				org.mockito.ArgumentMatchers.eq(9L), org.mockito.ArgumentMatchers.eq(101L), captor.capture());
		assertThat(captor.getValue().indicatorId()).isEqualTo(2L);
	}

	@Test
	void 자동_지표가_없으면_저장소를_부르지_않는다() {
		EvidenceAssessmentService service = new EvidenceAssessmentService(indicatorInputService, repository);

		service.recordFromAssessment(3L, 9L, 100L, facts(null, false, "ND"));

		verify(indicatorInputService).listActiveByRule("map");
		verify(indicatorInputService).listActiveByRule("diag");
		verify(indicatorInputService).listActiveByRule("site");
		verifyNoInteractions(repository);
	}
}
