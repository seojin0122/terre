package kr.terre.domain.reference.model;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PriorityThresholdsTest {
    @Test
    void 위치를_반영한_최소곱과_위치없는_최소점수를_구분한다() {
        var rules = new CompanyWorkbookData.Rules(Map.of("VH", 5, "H", 4, "M", 3),
                Map.of("HIGH", 3, "MID", 2, "ND", 0), Map.of(
                "VH", Map.of("HIGH", "FIRST", "MID", "FIRST", "ND", "FIRST"),
                "H", Map.of("HIGH", "FIRST", "MID", "CHECK", "ND", "FIRST"),
                "M", Map.of("HIGH", "CHECK", "MID", "REFERENCE", "ND", "CHECK")));
        assertThat(PriorityThresholds.of(rules)).containsExactlyInAnyOrderEntriesOf(Map.of(
                "priority.first_min", 10, "priority.check_min", 8,
                "priority.no_location.first_min", 4, "priority.no_location.check_min", 3));
    }

    @Test
    void 점수없는_수준과_없는_그룹의_기준은_만들지_않는다() {
        var rules = new CompanyWorkbookData.Rules(Map.of("NA", 0, "M", 3), Map.of("HIGH", 3), Map.of(
                "NA", Map.of("HIGH", "FIRST"), "ND", Map.of("HIGH", "CHECK"),
                "M", Map.of("LOW", "FIRST", "HIGH", "REFERENCE")));
        assertThat(PriorityThresholds.of(rules)).isEmpty();
        assertThat(PriorityThresholds.of(CompanyWorkbookData.Rules.empty())).isEmpty();
    }
}
