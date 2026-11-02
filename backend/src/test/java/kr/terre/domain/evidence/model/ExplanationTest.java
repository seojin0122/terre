package kr.terre.domain.evidence.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** 못 채운 이유의 종류별 필수 칸(해당 없음: 사유 / 측정 불가: 사유 · 개선 계획 / 추정값: 추정값 · 산출 방법 · 가정). */
class ExplanationTest {

	@Test
	void 해당_없음은_사유가_있으면_저장하고_추정값_칸은_남기지_않는다() {
		Explanation e = Explanation.of("NOT_MATERIAL", " 사업장 주변에 보호지역이 없음 ", null, "10t", "m", "a");
		assertThat(e.kind()).isEqualTo(ExplanationKind.NOT_MATERIAL);
		assertThat(e.reason()).isEqualTo("사업장 주변에 보호지역이 없음");
		assertThat(e.estimateValue()).isNull();
		assertThat(e.method()).isNull();
		assertThat(e.assumption()).isNull();
	}

	@Test
	void 측정_불가는_사유와_개선_계획이_모두_있어야_한다() {
		assertThat(Explanation.of("NOT_MEASURABLE", "장비 없음", "내년 측정 장비 도입", null, null, null).plan())
				.isEqualTo("내년 측정 장비 도입");
		assertThatThrownBy(() -> Explanation.of("NOT_MEASURABLE", "장비 없음", "  ", null, null, null))
				.isInstanceOf(InvalidEvidenceInputException.class).hasMessage("측정 불가는 개선 계획도 적어 주세요.");
		assertThatThrownBy(() -> Explanation.of("NOT_MEASURABLE", null, "계획", null, null, null))
				.isInstanceOf(InvalidEvidenceInputException.class).hasMessage("사유를 적어 주세요.");
	}

	@Test
	void 추정값은_추정값_산출_방법_가정이_각각_있어야_하고_사유_칸은_둘을_합쳐_채운다() {
		Explanation e = Explanation.of("ESTIMATE", null, null, "약 120 t", "전년 대비 비율", "생산량 동일");
		assertThat(e.estimateValue()).isEqualTo("약 120 t");
		assertThat(e.method()).isEqualTo("전년 대비 비율");
		assertThat(e.assumption()).isEqualTo("생산량 동일");
		assertThat(e.reason()).isEqualTo("산출 방법: 전년 대비 비율\n가정: 생산량 동일");
		assertThatThrownBy(() -> Explanation.of("ESTIMATE", "사유", null, " ", "방법", "가정"))
				.isInstanceOf(InvalidEvidenceInputException.class).hasMessage("추정값을 적어 주세요.");
		assertThatThrownBy(() -> Explanation.of("ESTIMATE", null, null, "120 t", "방법", null))
				.isInstanceOf(InvalidEvidenceInputException.class).hasMessage("추정값의 산출 방법과 가정을 각각 적어 주세요.");
		assertThatThrownBy(() -> Explanation.of("ESTIMATE", null, null, "120 t", null, "가정"))
				.isInstanceOf(InvalidEvidenceInputException.class).hasMessage("추정값의 산출 방법과 가정을 각각 적어 주세요.");
	}

	@Test
	void 종류가_없거나_모르는_종류면_거절한다() {
		for (String kind : new String[] { null, "", "SOMETHING", "not_material" }) {
			assertThatThrownBy(() -> Explanation.of(kind, "사유", null, null, null, null))
					.as("종류 %s", kind)
					.isInstanceOf(InvalidEvidenceInputException.class)
					.hasMessage("못 채운 이유의 종류는 해당 없음 · 측정 불가 · 추정값 중에서 골라 주세요.");
		}
	}
}
