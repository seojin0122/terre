package kr.terre.renewal.monitor;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MonitoringCsvTest {
    @Test void zeroIsARealMeasurementAndDuplicateMonthsRejectWholeFile(){
        var valid=MonitoringCsv.parse("항목,연월,측정값\nKPI,2026-11,0\n".getBytes(StandardCharsets.UTF_8),Map.of("KPI",1L));
        assertThat(valid.ok()).isTrue();assertThat(valid.rows().get(0).value()).isEqualByComparingTo(BigDecimal.ZERO);
        var invalid=MonitoringCsv.parse("항목,연월,측정값\nKPI,2026-11,0\nKPI,202611,1\n".getBytes(StandardCharsets.UTF_8),Map.of("KPI",1L));
        assertThat(invalid.ok()).isFalse();assertThat(invalid.errorCount()).isEqualTo(1);
    }
    @Test void reductionTargetAchievementAndZeroBaselineAreDistinct(){
        assertThat(KpiRules.achievement(new BigDecimal("100"),new BigDecimal("50"),new BigDecimal("75"))).isEqualTo(.5);
        assertThat(KpiRules.changeRate(BigDecimal.ZERO,BigDecimal.ZERO)).isNull();
        assertThat(KpiRules.changeRate(new BigDecimal("100"),BigDecimal.ZERO)).isEqualTo(-1);
    }
}

