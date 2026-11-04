package kr.terre.domain.evidence.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 진단 자동 근거(assessment)는 지금 사업장 입력과 일치할 때만 현재 근거이고, 기업 입력(manual)은 항상 현재인지 확인한다. */
class EvidenceReportRowTest {

	// 테스트에서 반복해서 쓰는 값들은 바꾸지 않을 부분(지표 번호 · 사업장 번호)만 채워 넣어 한 줄 레코드를 만든다
	private EvidenceReportRow rowOf(String originKey, String evidenceClass, Long assessmentRevision,
			Long currentRevision) {
		// null 로 둬도 되는 칸(출처 표시 · 값 · 파일명 등)은 이 테스트가 보지 않으므로 전부 null 로 둔다
		return new EvidenceReportRow(1L, 10L, null, null, evidenceClass, null, null, null, null, null, null,
				originKey, null, assessmentRevision, currentRevision);
	}

	@Test
	void 기업_입력_근거는_사업장_입력_번호가_달라도_항상_현재다() {
		// 준비(Given): origin_key 가 manual 이고, 진단 사업장 입력 번호는 비어 있고 지금 번호는 5
		EvidenceReportRow row = rowOf("manual", "SECURED", null, 5L);

		// 실행(When): 현재 근거인지 판단한다
		boolean current = row.isCurrent();

		// 검증(Then): manual 은 사업장 입력 번호와 무관하게 항상 현재다
		assertThat(current).isTrue();
	}

	@Test
	void 진단_자동_근거는_진단_때_사업장_입력_번호와_지금_번호가_같으면_현재다() {
		// 준비(Given): origin_key 가 assessment 이고, 진단 때 번호(3)와 지금 번호(3)가 같다
		EvidenceReportRow row = rowOf("assessment", "SECURED", 3L, 3L);

		// 실행(When): 현재 근거인지 판단한다
		boolean current = row.isCurrent();

		// 검증(Then): 두 번호가 같으므로(사업장 정보가 그대로) 현재 근거다
		assertThat(current).isTrue();
	}

	@Test
	void 진단_자동_근거는_진단_때_사업장_입력_번호와_지금_번호가_다르면_현재가_아니다() {
		// 준비(Given): origin_key 가 assessment 이고, 진단 때 번호(3)와 지금 번호(4)가 다르다(그 뒤 사업장 정보가 바뀜)
		EvidenceReportRow row = rowOf("assessment", "SECURED", 3L, 4L);

		// 실행(When): 현재 근거인지 판단한다
		boolean current = row.isCurrent();

		// 검증(Then): 사업장 정보가 바뀐 뒤 다시 진단하지 않았으므로 과거 근거다
		assertThat(current).isFalse();
	}

	@Test
	void 진단_자동_근거인데_진단_때_사업장_입력_번호가_없으면_현재가_아니다() {
		// 준비(Given): origin_key 가 assessment 인데 진단 때 사업장 입력 번호가 비어 있다(옛 자료)
		EvidenceReportRow row = rowOf("assessment", "SECURED", null, 4L);

		// 실행(When): 현재 근거인지 판단한다
		boolean current = row.isCurrent();

		// 검증(Then): 비교할 값이 없으므로(null) 현재라고 볼 수 없다
		assertThat(current).isFalse();
	}

}
