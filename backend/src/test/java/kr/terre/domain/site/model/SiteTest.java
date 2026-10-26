package kr.terre.domain.site.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SiteTest {

	@ParameterizedTest
	@CsvSource({"1.234,1.23", "2.345,2.35", "0.004,0.00", "0.005,0.01", "0,0.00", "99999999.99,99999999.99",
			"1e-1000000000,0.00"})
	void 면적은_DB와_같이_소수_둘째_자리로_반올림한다(String area, String expected) {
		assertThat(siteWithArea(new BigDecimal(area)).areaHa()).isEqualByComparingTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = {"-0.001", "100000000", "99999999.995"})
	void 저장_범위를_벗어난_면적은_거절한다(String area) {
		assertThatThrownBy(() -> siteWithArea(new BigDecimal(area)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 비어_있는_면적은_영으로_바꾸지_않는다() {
		assertThat(siteWithArea(null).areaHa()).isNull();
	}

	@ParameterizedTest
	@CsvSource({"1250.555,1250.56", "1250.554,1250.55", "0.004,0.00", "0.005,0.01", "0,0.00",
			"999999999999.99,999999999999.99"})
	void 규모는_DB와_같이_제곱미터_소수_둘째_자리로_반올림한다(String scale, String expected) {
		assertThat(siteWithScale(new BigDecimal(scale)).scaleM2()).isEqualByComparingTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = {"-0.001", "1000000000000", "999999999999.995"})
	void 저장_범위를_벗어난_규모는_거절한다(String scale) {
		assertThatThrownBy(() -> siteWithScale(new BigDecimal(scale)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 비어_있는_규모는_영으로_바꾸지_않는다() {
		assertThat(siteWithScale(null).scaleM2()).isNull();
	}

	private static Site siteWithArea(BigDecimal areaHa) {
		return new Site(null, 3L, "시험 사업장", 37.5, 127.0, null, areaHa,
				null, null, null, null, null, null);
	}

	private static Site siteWithScale(BigDecimal scaleM2) {
		return new Site(null, 3L, "시험 사업장", 37.5, 127.0, null, null,
				null, null, null, null, scaleM2, null);
	}
}
