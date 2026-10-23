package kr.terre.domain.site.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class EnergyModeTest {

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"SOLAR"})
	void 선택형_업종은_사용자가_선택한_발전원을_유지한다(String selected) {
		assertThat(EnergyMode.fromCode("select").selectedEnergySource(selected)).isEqualTo(selected);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"auto", "none"})
	void 선택하지_않는_업종은_사용자_발전원을_비운다(String mode) {
		assertThat(EnergyMode.fromCode(mode).selectedEnergySource("SOLAR")).isNull();
	}
}
