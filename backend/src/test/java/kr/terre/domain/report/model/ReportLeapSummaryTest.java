package kr.terre.domain.report.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import kr.terre.domain.report.model.ReportLeapSummary.Indicator;
import org.junit.jupiter.api.Test;

class ReportLeapSummaryTest {

    @Test
    void 복수_단계는_각각_세고_공시코드만_중복을_제거한다() {
        var result = ReportLeapSummary.create(List.of(
                new Indicator("E·A", "StrategyA", true),
                new Indicator("E, A", "StrategyA", false),
                new Indicator("A P", "StrategyB", true),
                new Indicator("A·A", "StrategyC", true)), List.of());

        assertThat(result.get("basis")).isEqualTo("TNFD 권고안 기준 요약");
        var stages = stages(result);
        assertThat(stages).extracting(stage -> stage.get("code")).containsExactly("L", "E", "A", "P");
        assertThat(stages.get(1)).containsEntry("total", 2).containsEntry("fulfilled", 1)
                .containsEntry("disclosures", List.of("StrategyA"));
        assertThat(stages.get(2)).containsEntry("total", 4).containsEntry("fulfilled", 3)
                .containsEntry("disclosures", List.of("StrategyA", "StrategyB", "StrategyC"));
        assertThat(stages.get(3)).containsEntry("total", 1).containsEntry("fulfilled", 1);
    }

    @Test
    void 단계가_없는_항목은_빼고_네_단계와_빈_값은_유지한다() {
        var stages = stages(ReportLeapSummary.create(List.of(
                new Indicator(null, "GovernanceA", true),
                new Indicator("", "GovernanceB", true),
                new Indicator("UNKNOWN", "GovernanceC", true)), List.of()));

        assertThat(stages).hasSize(4);
        for (var stage : stages) {
            assertThat(stage).containsEntry("total", 0).containsEntry("fulfilled", 0)
                    .containsEntry("disclosures", List.of());
        }
        assertThat(stages.get(0)).containsEntry("value", "등록된 사업장 없음");
        assertThat(stages.subList(1, 4)).allSatisfy(stage -> assertThat(stage).containsEntry("value", null));
    }

    @Test
    void 사업장은_있지만_면적이_모두_비어_있으면_입력전으로_표시한다() {
        var result = ReportLeapSummary.create(List.of(), Arrays.asList(null, null));

        assertThat(stages(result).get(0).get("value")).isEqualTo("사업장 2곳 · 면적 입력 전");
    }

    @Test
    void 실제_면적_0은_빈_값과_달리_입력된_면적으로_센다() {
        var result = ReportLeapSummary.create(List.of(), Arrays.asList(BigDecimal.ZERO, null));

        assertThat(stages(result).get(0).get("value"))
                .isEqualTo("사업장 2곳 · 면적 합계 0 ha(0 km²) (면적을 적은 1곳)");
    }

    @Test
    void 면적은_모든_사업장의_부지_면적을_더하고_다른_단계에_붙이지_않는다() {
        var result = ReportLeapSummary.create(List.of(new Indicator("L", "Locate", false)),
                List.of(new BigDecimal("12.30"), new BigDecimal("0.10")));

        var stages = stages(result);
        assertThat(stages.get(0)).containsEntry("total", 1).containsEntry("fulfilled", 0)
                .containsEntry("value", "사업장 2곳 · 면적 합계 12.40 ha(0.124 km²)");
        assertThat(stages.subList(1, 4)).allSatisfy(stage -> assertThat(stage).containsEntry("value", null));
    }

    @Test
    void 아주_작은_양의_면적은_0제곱킬로미터로_표시하지_않는다() {
        var result = ReportLeapSummary.create(List.of(), List.of(new BigDecimal("0.01")));

        assertThat(stages(result).get(0).get("value"))
                .isEqualTo("사업장 1곳 · 면적 합계 0.01 ha(0.001 km² 미만)");
    }

    @Test
    void 호출자가_준_TNFD_항목_판정을_그대로_단계별로_요약한다() {
        var result = ReportLeapSummary.create(List.of(
                new Indicator("L", "LocateA", true),
                new Indicator("L", "LocateA", false),
                new Indicator("E", "StrategyA", false),
                new Indicator("P", "MetricsA", true)), List.of(new BigDecimal("1000")));

        var stages = stages(result);
        assertThat(stages.get(0)).containsEntry("total", 2).containsEntry("fulfilled", 1)
                .containsEntry("value", "사업장 1곳 · 면적 합계 1,000 ha(10 km²)");
        assertThat(stages.get(1)).containsEntry("total", 1).containsEntry("fulfilled", 0);
        assertThat(stages.get(2)).containsEntry("total", 0).containsEntry("fulfilled", 0);
        assertThat(stages.get(3)).containsEntry("total", 1).containsEntry("fulfilled", 1);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> stages(Map<String, Object> result) {
        return (List<Map<String, Object>>) result.get("stages");
    }
}
