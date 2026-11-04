package kr.terre.domain.report.model;

import static org.assertj.core.api.Assertions.*;

import java.util.List;
import kr.terre.domain.report.model.IndicatorFulfillment.SiteState;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import org.junit.jupiter.api.Test;

class IndicatorFulfillmentTest {

	@Test void 사업장_구분_없는_근거항목은_충족하면_설명을_보지_않는다() {
		assertThat(IndicatorFulfillment.singleScope(true, true)).isEqualTo(Status.FULFILLED);
	}

	@Test void 사업장_구분_없는_근거항목은_미충족이고_설명이_있으면_설명완료다() {
		assertThat(IndicatorFulfillment.singleScope(false, true)).isEqualTo(Status.EXPLAINED);
	}

	@Test void 사업장_구분_없는_근거항목은_미충족이고_설명이_없으면_미충족이다() {
		assertThat(IndicatorFulfillment.singleScope(false, false)).isEqualTo(Status.OPEN);
	}

	@Test void 등록한_사업장이_없으면_사업장별_근거항목은_미충족이다() {
		assertThat(IndicatorFulfillment.acrossSites(List.of())).isEqualTo(Status.OPEN);
	}

	@Test void 등록한_사업장_모두가_충족해야_기업_전체가_충족이다() {
		var sites = List.of(new SiteState(1, true, false), new SiteState(2, true, false));
		assertThat(IndicatorFulfillment.acrossSites(sites)).isEqualTo(Status.FULFILLED);
	}

	@Test void 한_사업장만_충족해도_기업_전체는_충족이_아니다() {
		var sites = List.of(new SiteState(1, true, false), new SiteState(2, false, false));
		assertThat(IndicatorFulfillment.acrossSites(sites)).isEqualTo(Status.OPEN);
	}

	@Test void 충족하지_못한_사업장_모두가_설명을_적었으면_기업_전체는_설명완료다() {
		var sites = List.of(new SiteState(1, true, false), new SiteState(2, false, true));
		assertThat(IndicatorFulfillment.acrossSites(sites)).isEqualTo(Status.EXPLAINED);
	}

	@Test void 설명을_적지_않은_사업장이_하나라도_있으면_설명완료가_아니다() {
		var sites = List.of(new SiteState(1, false, true), new SiteState(2, false, false));
		assertThat(IndicatorFulfillment.acrossSites(sites)).isEqualTo(Status.OPEN);
	}
}
