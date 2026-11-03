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

	@Test
	void 현재_근거이고_기업입력_미충족이_아니면_충족_판정에_쓴다() {
		// 준비(Given): manual 이라 항상 현재이고, 근거 분류는 SECURED(기업입력 미충족이 아님)
		EvidenceReportRow row = rowOf("manual", "SECURED", null, null);

		// 실행(When): 충족 판정에 쓸 근거인지 판단한다
		boolean qualifies = row.qualifies();

		// 검증(Then): 현재 근거이고 CORP_INPUT 이 아니므로 충족 판정에 쓴다
		assertThat(qualifies).isTrue();
	}

	@Test
	void 현재_근거여도_기업입력_미충족_분류면_충족_판정에_쓰지_않는다() {
		// 준비(Given): manual 이라 항상 현재이지만, 근거 분류가 기업입력 미충족(CORP_INPUT)이다
		EvidenceReportRow row = rowOf("manual", "CORP_INPUT", null, null);

		// 실행(When): 충족 판정에 쓸 근거인지 판단한다
		boolean qualifies = row.qualifies();

		// 검증(Then): 분류가 CORP_INPUT 이면 근거 분류와 무관하게 미충족 취급이라 쓰지 않는다
		assertThat(qualifies).isFalse();
	}

	@Test
	void 현재_근거가_아니면_근거_분류와_무관하게_충족_판정에_쓰지_않는다() {
		// 준비(Given): assessment 이고 사업장 입력 번호가 달라 현재가 아니다. 근거 분류는 SECURED(원래라면 충족)
		EvidenceReportRow row = rowOf("assessment", "SECURED", 3L, 4L);

		// 실행(When): 충족 판정에 쓸 근거인지 판단한다
		boolean qualifies = row.qualifies();

		// 검증(Then): 현재 근거가 아니므로(과거 자료) 근거 분류가 좋아도 판정에 쓰지 않는다
		assertThat(qualifies).isFalse();
	}
}
