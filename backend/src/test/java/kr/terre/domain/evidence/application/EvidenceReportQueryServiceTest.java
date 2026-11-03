package kr.terre.domain.evidence.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import kr.terre.domain.evidence.model.EvidenceReportRepository;
import kr.terre.domain.evidence.model.EvidenceReportRow;
import kr.terre.domain.evidence.model.ExplanationKind;
import kr.terre.domain.evidence.model.SavedExplanation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** report 도메인이 쓰는 근거 조회 창구가 저장소 포트의 결과를 그대로 돌려주는지 확인한다. */
@ExtendWith(MockitoExtension.class)
class EvidenceReportQueryServiceTest {

	@Mock EvidenceReportRepository repository;
	@InjectMocks EvidenceReportQueryService service;

	@Test
	void 공시_기준에_속한_근거_전부를_저장소에서_그대로_돌려준다() {
		// 준비(Given): 저장소가 돌려줄 근거 한 줄(1번 기업, TNFD)
		EvidenceReportRow row = new EvidenceReportRow(1L, 10L, "MANUAL", "기업 입력", "SECURED", "PREDICTED", "정책 있음",
				null, null, null, "manual", OffsetDateTime.now(), null, null);
		when(repository.findByOrgAndFramework(1L, "TNFD")).thenReturn(List.of(row));

		// 실행(When): 서비스의 공개 조회 메서드를 호출한다
		List<EvidenceReportRow> result = service.evidenceOf(1L, "TNFD");

		// 검증(Then): 저장소가 돌려준 목록을 그대로 돌려준다(가공하지 않는다)
		assertThat(result).containsExactly(row);
	}

	@Test
	void 근거항목별_설명_완료_사유를_저장소에서_그대로_돌려준다() {
		// 준비(Given): 근거항목 5번, 기업 공통(사업장 번호 0L) 설명 완료 한 건
		SavedExplanation explanation = new SavedExplanation(ExplanationKind.NOT_MATERIAL, "해당 없음", null, null, null,
				null, OffsetDateTime.now());
		Map<Long, Map<Long, SavedExplanation>> fromRepo = Map.of(5L, Map.of(0L, explanation));
		when(repository.explanationsByOrgAndFramework(1L, "TNFD")).thenReturn(fromRepo);

		// 실행(When): 서비스의 공개 조회 메서드를 호출한다
		Map<Long, Map<Long, SavedExplanation>> result = service.explanationsOf(1L, "TNFD");

		// 검증(Then): 저장소가 돌려준 맵을 그대로 돌려준다(가공하지 않는다)
		assertThat(result).isEqualTo(fromRepo);
	}
}
