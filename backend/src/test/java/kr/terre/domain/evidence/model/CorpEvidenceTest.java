package kr.terre.domain.evidence.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** 기업 입력 근거의 입력 방식별 검사와 근거항목별 충족 기준. */
class CorpEvidenceTest {

	@Test
	void 글_근거항목은_글이나_파일_하나가_있으면_충족이고_모두_비우면_미충족이다() {
		// 실행(When)+검증(Then): 글만 있으면 충족, 앞뒤 공백은 지운다
		CorpEvidence text = CorpEvidence.of("text", "  생물다양성 정책 수립  ", null, null, null, true, null);
		assertThat(text.valueText()).isEqualTo("생물다양성 정책 수립");
		assertThat(text.filled()).isTrue();
		assertThat(text.evidenceClass()).isEqualTo("SECURED");
		// 실행(When)+검증(Then): 파일만 있어도 충족이다
		assertThat(CorpEvidence.of("text", null, null, null, 7L, false, null).filled()).isTrue();
		// 실행(When)+검증(Then): 입력 방식이 없으면 글 근거항목으로 본다
		assertThat(CorpEvidence.of(null, "내용", null, null, null, true, null).filled()).isTrue();
		// 실행(When)+검증(Then): 글 · 파일을 모두 비우면 다시 미충족(CORP_INPUT)이다
		CorpEvidence empty = CorpEvidence.of("text", "   ", null, null, null, true, null);
		assertThat(empty.valueText()).isNull();
		assertThat(empty.filled()).isFalse();
		assertThat(empty.evidenceClass()).isEqualTo("CORP_INPUT");
	}

	@Test
	void 숫자_근거항목은_숫자_값을_숫자_단위_글로도_남기고_숫자가_아닌_글은_거절한다() {
		// 실행(When)+검증(Then): 숫자 값과 단위는 "숫자 단위" 글로 함께 남는다
		CorpEvidence num = CorpEvidence.of("number", null, new BigDecimal("1200.5"), " m³ ", null, true, null);
		assertThat(num.valueText()).isEqualTo("1200.5 m³");
		assertThat(num.valueNum()).isEqualByComparingTo("1200.5");
		assertThat(num.unit()).isEqualTo("m³");
		assertThat(num.filled()).isTrue();
		// 실행(When)+검증(Then): 천 단위 쉼표와 뒤에 붙인 단위가 있는 글도 숫자로 받는다
		assertThat(CorpEvidence.of("number", "1,200 m³", null, null, null, true, null).filled()).isTrue();
		// 실행(When)+검증(Then): 숫자가 아닌 글은 거절한다
		assertThatThrownBy(() -> CorpEvidence.of("number", "많음", null, null, null, true, null))
				.isInstanceOf(InvalidEvidenceInputException.class)
				.hasMessage("숫자로 적어 주세요. 단위는 숫자 뒤에 붙여 써도 됩니다(예: 1,200 m³).");
	}

	@Test
	void 숫자_값은_숫자_근거항목에서만_받고_단위만_주면_거절한다() {
		// 실행(When)+검증(Then): 글 근거항목에 숫자 값을 주면 거절한다
		assertThatThrownBy(() -> CorpEvidence.of("text", null, BigDecimal.ONE, null, null, true, null))
				.isInstanceOf(InvalidEvidenceInputException.class)
				.hasMessage("숫자 근거항목에서만 숫자 값을 입력합니다.");
		// 실행(When)+검증(Then): 숫자 없이 단위만 주면 거절한다
		assertThatThrownBy(() -> CorpEvidence.of("number", "12", null, "kg", null, true, null))
				.isInstanceOf(InvalidEvidenceInputException.class)
				.hasMessage("단위와 함께 숫자 값을 입력해 주세요.");
	}

	@Test
	void 파일_근거항목은_파일이_있어야_충족이고_글만으로는_받지_않는다() {
		// 실행(When)+검증(Then): 새 파일이 있으면 충족이다
		assertThat(CorpEvidence.of("file", "설명", null, null, 3L, false, null).filled()).isTrue();
		// 실행(When)+검증(Then): 새 파일이 없어도 붙여 둔 파일이 남아 있으면 충족이다
		assertThat(CorpEvidence.of("file", "설명", null, null, null, false, 9L).filled()).isTrue();
		// 실행(When)+검증(Then): 붙여 둔 파일을 떼고 글만 주면 거절한다
		assertThatThrownBy(() -> CorpEvidence.of("file", "설명", null, null, null, true, 9L))
				.isInstanceOf(InvalidEvidenceInputException.class)
				.hasMessage("이 근거항목은 근거 파일을 첨부해야 합니다.");
		// 실행(When)+검증(Then): 글도 파일도 없으면 저장은 되지만 미충족이다
		assertThat(CorpEvidence.of("file", null, null, null, null, true, 9L).filled()).isFalse();
	}

	@Test
	void 새로_넣는_기업_입력_근거의_신뢰도는_검증_전이다() {
		// 검증(Then): 새 근거의 신뢰도는 PREDICTED(Potential)다. 기존 근거의 보존은 ReportItemInputIntegrationTest 가 본다
		assertThat(CorpEvidence.INITIAL_VERIFICATION).isEqualTo("PREDICTED");
	}
}
