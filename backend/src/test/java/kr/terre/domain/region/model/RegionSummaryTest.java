package kr.terre.domain.region.model;

import static org.assertj.core.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RegionSummaryTest {
    @Test
    void 코드는_공백과_중복을_제거하고_안정적으로_정렬한다() {
        assertThat(RegionCodes.parse(" 112002 ,112001,112002 ").values())
                .containsExactly("112001", "112002");
    }

    @Test
    void 빈값과_잘못된_코드와_최대개수_초과를_거절한다() {
        for (String value : new String[]{null, "", "11,", "abc", "11' OR true--", "1"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> RegionCodes.parse(value));
        }
        String twenty = IntStream.range(10, 30).mapToObj(String::valueOf).collect(Collectors.joining(","));
        assertThat(RegionCodes.parse(twenty).values()).hasSize(20);
        assertThatIllegalArgumentException().isThrownBy(() -> RegionCodes.parse(twenty + ",30"));
    }

    @Test
    void 고도는_셀수로_가중하며_음수와_영을_보존한다() {
        var rows = List.of(elevation("11", -10, 0, -5, 1), elevation("12", 0, 20, 15, 3));
        var result = ElevationSummary.combine(rows, 2, false);
        assertThat(result.minM()).isEqualByComparingTo("-10");
        assertThat(result.maxM()).isEqualByComparingTo("20");
        assertThat(result.meanM()).isEqualByComparingTo("10.0");
        assertThat(ElevationSummary.combine(List.of(elevation("11", 0, 0, 0, 1)), 1, false).meanM())
                .isEqualByComparingTo("0");
    }

    @Test
    void 빠진_고도와_중복_도형은_평균을_추정하지_않는다() {
        var valid = elevation("11", 0, 10, 5, 1);
        assertThat(ElevationSummary.combine(List.of(valid), 2, false)).isNull();
        assertThat(ElevationSummary.combine(List.of(valid), 1, true)).isNull();
        assertThat(ElevationSummary.combine(List.of(elevation("11", 0, 0, 0, 0)), 1, false)).isNull();
        assertThat(ElevationSummary.combine(List.of(new RegionElevation("11", null, null, null, 1, null)), 1, false)).isNull();
        assertThat(ElevationSummary.combine(List.of(), 0, false)).isNull();
    }

    @Test
    void 가중_셀수의_합이_int_범위를_넘어도_넘치지_않는다() {
        var rows = List.of(elevation("11", 0, 10, 5, Integer.MAX_VALUE),
                elevation("12", 0, 10, 5, Integer.MAX_VALUE));
        assertThat(ElevationSummary.combine(rows, 2, false).meanM()).isEqualByComparingTo("5");
    }

    @Test
    void 유효한_고도_자료가_하나도_없으면_행이_있어도_NO_DATA다() {
        var empty = new RegionElevation("11", null, null, null, 0, "가상 DEM");
        var noCells = elevation("12", 0, 10, 5, 0);
        var missingValue = new RegionElevation("13", BigDecimal.ZERO, BigDecimal.TEN, null, 1, "가상 DEM");
        assertThat(ElevationSummary.status(List.of(), 1, false)).isEqualTo(ElevationSummary.Status.NO_DATA);
        for (var row : List.of(empty, noCells, missingValue)) {
            assertThat(ElevationSummary.status(List.of(row), 1, false)).isEqualTo(ElevationSummary.Status.NO_DATA);
            assertThat(ElevationSummary.combine(List.of(row), 1, false)).isNull();
        }
        assertThat(ElevationSummary.status(List.of(empty, noCells), 2, true)).isEqualTo(ElevationSummary.Status.NO_DATA);
    }

    @Test
    void 고도는_유효_자료의_완전성과_도형_중복을_함께_구분한다() {
        var valid = elevation("11", -10, 10, 0, 1);
        var empty = new RegionElevation("12", null, null, null, 0, "가상 DEM");
        assertThat(ElevationSummary.status(List.of(valid), 1, false)).isEqualTo(ElevationSummary.Status.AVAILABLE);
        assertThat(ElevationSummary.status(List.of(valid), 2, false)).isEqualTo(ElevationSummary.Status.PARTIAL);
        assertThat(ElevationSummary.status(List.of(valid, empty), 2, false)).isEqualTo(ElevationSummary.Status.PARTIAL);
        assertThat(ElevationSummary.status(List.of(valid), 1, true)).isEqualTo(ElevationSummary.Status.PARTIAL);
    }

    private RegionElevation elevation(String code, int min, int max, int mean, int cells) {
        return new RegionElevation(code, BigDecimal.valueOf(min), BigDecimal.valueOf(max),
                BigDecimal.valueOf(mean), cells, "가상 DEM");
    }
}
