package kr.terre.domain.evidence.application;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.disclosure.application.IndicatorInputService.ActiveIndicatorByRule;
import kr.terre.domain.evidence.model.EvidenceAssessmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class EvidenceAssessmentServiceTest {

	// diag 규칙 지표 목록을 읽는 공시 도메인 공개 서비스를 가짜로 대체한다.
	@Mock
	IndicatorInputService indicatorInputService;

	// 진단 자동 근거 저장소 포트를 가짜로 대체한다.
	@Mock
	EvidenceAssessmentRepository repository;

	@Test
	void 진단을_저장하면_diag_지표마다_그_지표의_근거분류로_자동근거를_남긴다() {
		// 준비(Given): 지금 쓰는 diag 규칙 지표가 두 건이다 — 1번은 OBTAINABLE, 2번은 SECURED.
		given(indicatorInputService.listActiveByRule("diag")).willReturn(List.of(
				new ActiveIndicatorByRule(1L, "OBTAINABLE"),
				new ActiveIndicatorByRule(2L, "SECURED")));
		// 준비(Given): 가짜들을 넣어 테스트 대상 서비스를 만든다.
		EvidenceAssessmentService service = new EvidenceAssessmentService(indicatorInputService, repository);

		// 실행(When): 기업 3, 사업장 9, 진단 100 번으로 자동 근거를 남긴다.
		service.recordFromAssessment(3L, 9L, 100L);

		// 검증(Then): 지표마다 한 번씩, 받은 orgId·siteId·assessmentId·그 지표의 evidenceClass 그대로 불려야 한다.
		verify(repository).upsertAssessmentEvidence(3L, 9L, 1L, 100L, "OBTAINABLE");
		verify(repository).upsertAssessmentEvidence(3L, 9L, 2L, 100L, "SECURED");
	}

	@Test
	void 지표의_근거분류가_없으면_OBTAINABLE로_대신한다() {
		// 준비(Given): diag 규칙 지표 1건인데 evidenceClass 가 비어 있다(카탈로그에 안 채워진 경우).
		given(indicatorInputService.listActiveByRule("diag"))
				.willReturn(List.of(new ActiveIndicatorByRule(1L, null)));
		EvidenceAssessmentService service = new EvidenceAssessmentService(indicatorInputService, repository);

		// 실행(When): 기업 3, 사업장 9, 진단 100 번으로 자동 근거를 남긴다.
		service.recordFromAssessment(3L, 9L, 100L);

		// 검증(Then): evidence.class 칸은 NOT NULL 이라 null 대신 "OBTAINABLE" 로 불려야 한다.
		verify(repository).upsertAssessmentEvidence(3L, 9L, 1L, 100L, "OBTAINABLE");
	}

	@Test
	void diag_지표가_없으면_저장소를_부르지_않는다() {
		// 준비(Given): 지금 쓰는 diag 규칙 지표가 하나도 없다.
		given(indicatorInputService.listActiveByRule("diag")).willReturn(List.of());
		EvidenceAssessmentService service = new EvidenceAssessmentService(indicatorInputService, repository);

		// 실행(When): 기업 3, 사업장 9, 진단 100 번으로 자동 근거를 남기려 한다.
		service.recordFromAssessment(3L, 9L, 100L);

		// 검증(Then): 남길 지표가 없으므로 저장소를 한 번도 부르면 안 된다.
		verifyNoInteractions(repository);
	}

	@Test
	void 진단_후에는_map과_site_규칙_지표도_자동_근거_대상으로_읽는다() {
		// 지도 분석과 사업장 등록 값도 같은 진단에서 자동 근거를 만드는 대상이다.
		given(indicatorInputService.listActiveByRule("diag")).willReturn(List.of());
		EvidenceAssessmentService service = new EvidenceAssessmentService(indicatorInputService, repository);

		service.recordFromAssessment(3L, 9L, 100L);

		verify(indicatorInputService).listActiveByRule("map");
		verify(indicatorInputService).listActiveByRule("site");
	}
}
