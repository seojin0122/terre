package kr.terre.domain.report.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EvidenceQualificationTest {

	@Test
	void 지표_규칙과_다른_출처는_분류가_확보완료여도_충족하지_않는다() {
		assertThat(EvidenceQualification.qualifies("corp", "text", "assessment", true, "진단", null, null)).isFalse();
		assertThat(EvidenceQualification.qualifies("diag", "auto", "manual", true, "직접 입력", null, null)).isFalse();
		assertThat(EvidenceQualification.qualifies("monitor", null, "assessment", true, "진단", null, null)).isFalse();
		assertThat(EvidenceQualification.qualifies("monitor", null, "monitoring:7", true, "측정", null, null)).isTrue();
	}

	@Test
	void 숫자_영은_유효하고_파일_입력은_실제_첨부가_필요하다() {
		assertThat(EvidenceQualification.qualifies("corp", "number", "manual", true, "0", BigDecimal.ZERO, null)).isTrue();
		assertThat(EvidenceQualification.qualifies("corp", "number", "manual", true, "정책 설명", null, null)).isFalse();
		assertThat(EvidenceQualification.qualifies("corp", "file", "manual", true, "과거 글", null, null)).isFalse();
		assertThat(EvidenceQualification.qualifies("corp", "file", "manual", true, null, null, 9L)).isTrue();
	}

	@Test
	void 만료된_자동_근거는_충족하지_않는다() {
		assertThat(EvidenceQualification.qualifies("diag", "auto", "assessment", false, "과거 진단", null, null)).isFalse();
	}

	@Test
	void 내용이_없는_예전_자동_행은_재진단_전까지_충족하지_않는다() {
		assertThat(EvidenceQualification.qualifies("diag", "auto", "assessment", true, null, null, null)).isFalse();
		assertThat(EvidenceQualification.qualifies("map", "auto", "assessment", true, "위치 분석", null, null)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings={"number", "text", "file"})
	void 검토한_PDF_범위는_기업의_대표_입력이나_단일_숫자로_자동_충족하지_않는다(String inputType) {
		assertThat(EvidenceQualification.qualifies("corp", inputType, "pdf-range:7:0", true,
				"BOD 1.2 ~ 4.5 mg/L (2025년, PDF 1쪽)", null, 9L)).isFalse();
		assertThat(EvidenceQualification.qualifies("corp", inputType, "pdf-range:7:0", true,
				"1.2 mg/L", new BigDecimal("1.2"), 9L)).isFalse();
	}
}
