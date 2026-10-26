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

	private static Site siteWithArea(BigDecimal areaHa) {
		return new Site(null, 3L, "시험 사업장", 37.5, 127.0, null, areaHa,
				null, null, null, null, null, null);
	}
}
