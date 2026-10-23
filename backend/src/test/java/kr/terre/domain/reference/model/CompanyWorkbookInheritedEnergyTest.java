package kr.terre.domain.reference.model;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.terre.domain.reference.model.CompanyWorkbookData.Industry;
import kr.terre.domain.reference.model.CompanyWorkbookData.Rules;
import kr.terre.domain.reference.model.CompanyWorkbookData.Source;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompanyWorkbookInheritedEnergyTest {
    private static final String ENERGY_CODE = "시험_발전원";
    private static final String FAILURE_MESSAGE = "자동 발전원 참조를 승계할 기존 목록과 활성 버전의 압력 자료가 부족합니다";
    private static final Set<String> PRESSURE_CODES = Set.of("P01", "P02", "P03", "P04", "P05", "P06", "P07",
            "P08", "P09", "P10", "P11", "P12", "P13");

    private CompanyWorkbookData data(String mode, String energySource) {
        var source = new Source("02_시험", 2, Map.of("energy_source_id_auto", 3));
        var industry = new Industry("35119", "시험 발전업", 1, mode, energySource, null, Map.of("P01", "ND"), source);
        return new CompanyWorkbookData(null, null, List.of(), List.of(industry), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), Rules.empty());
    }

    @Test
    void 자동_발전원의_압력_13개가_모두_있으면_승계를_허용한다() {
        assertThatCode(() -> CompanyWorkbookValidator.requireInheritedEnergySources(data("auto", ENERGY_CODE),
                Map.of(ENERGY_CODE, PRESSURE_CODES))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void 자동_발전원_참조가_비어_있으면_승계를_거절한다(String energySource) {
        Map<String, Set<String>> available = energySource == null ? Map.of() : Map.of(energySource, PRESSURE_CODES);

        assertThatThrownBy(() -> CompanyWorkbookValidator.requireInheritedEnergySources(data("auto", energySource), available))
                .isInstanceOf(IllegalStateException.class).hasMessage(FAILURE_MESSAGE);
    }

    @Test
    void 다른_발전원의_압력만_있으면_승계를_거절하고_원본_코드를_노출하지_않는다() {
        assertThatThrownBy(() -> CompanyWorkbookValidator.requireInheritedEnergySources(data("auto", ENERGY_CODE),
                Map.of("다른_시험_발전원", PRESSURE_CODES)))
                .isInstanceOf(IllegalStateException.class).hasMessage(FAILURE_MESSAGE).hasMessageNotContaining(ENERGY_CODE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"P01", "P02", "P03", "P04", "P05", "P06", "P07", "P08", "P09", "P10", "P11", "P12", "P13"})
    void 필수_압력_하나가_빠지면_다른_압력이_있어도_승계를_거절한다(String missingPressure) {
        var available = new HashSet<>(PRESSURE_CODES);
        available.remove(missingPressure);
        available.add("P99");

        assertThatThrownBy(() -> CompanyWorkbookValidator.requireInheritedEnergySources(data("auto", ENERGY_CODE),
                Map.of(ENERGY_CODE, available))).isInstanceOf(IllegalStateException.class).hasMessage(FAILURE_MESSAGE);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"select", "none"})
    void 자동_방식이_아닌_업종은_승계할_발전원_자료가_필요하지_않다(String mode) {
        assertThatCode(() -> CompanyWorkbookValidator.requireInheritedEnergySources(data(mode, null), Map.of()))
                .doesNotThrowAnyException();
    }
}
