package kr.terre.domain.region.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

public record ElevationSummary(BigDecimal minM, BigDecimal maxM, BigDecimal meanM, String source) {
    public enum Status { AVAILABLE, NO_DATA, PARTIAL }

    /** 빈 고도 행도 유효한 자료가 아니며, 일부 지역만 계산 가능할 때만 일부 누락으로 구분한다. */
    public static Status status(List<RegionElevation> rows, int expected, boolean overlapping) {
        long available = rows.stream().filter(ElevationSummary::hasData).count();
        if (available == 0 || expected <= 0) return Status.NO_DATA;
        return !overlapping && rows.size() == expected && available == expected ? Status.AVAILABLE : Status.PARTIAL;
    }

    public static ElevationSummary combine(List<RegionElevation> rows, int expected, boolean overlapping) {
        if (status(rows, expected, overlapping) != Status.AVAILABLE) return null;
        BigDecimal cells = rows.stream().map(r -> BigDecimal.valueOf(r.cells())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal weighted = rows.stream().map(r -> r.meanM().multiply(BigDecimal.valueOf(r.cells())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new ElevationSummary(rows.stream().map(RegionElevation::minM).min(BigDecimal::compareTo).orElseThrow(),
                rows.stream().map(RegionElevation::maxM).max(BigDecimal::compareTo).orElseThrow(),
                weighted.divide(cells, 1, RoundingMode.HALF_UP),
                rows.stream().map(RegionElevation::source).filter(Objects::nonNull).distinct().sorted().collect(Collectors.joining(" · ")));
    }

    private static boolean hasData(RegionElevation row) {
        return row.cells() > 0 && row.minM() != null && row.maxM() != null && row.meanM() != null;
    }
}
