package kr.terre.domain.region.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

public record ElevationSummary(BigDecimal minM, BigDecimal maxM, BigDecimal meanM, String source) {
    public enum Status { AVAILABLE, NO_DATA, PARTIAL }
    public static ElevationSummary combine(List<RegionElevation> rows, int expected, boolean overlapping) {
        if (expected <= 0 || overlapping || rows.size() != expected || rows.stream().anyMatch(r -> r.cells() <= 0
                || r.minM() == null || r.maxM() == null || r.meanM() == null)) return null;
        BigDecimal cells = rows.stream().map(r -> BigDecimal.valueOf(r.cells())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal weighted = rows.stream().map(r -> r.meanM().multiply(BigDecimal.valueOf(r.cells())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new ElevationSummary(rows.stream().map(RegionElevation::minM).min(BigDecimal::compareTo).orElseThrow(),
                rows.stream().map(RegionElevation::maxM).max(BigDecimal::compareTo).orElseThrow(),
                weighted.divide(cells, 1, RoundingMode.HALF_UP),
                rows.stream().map(RegionElevation::source).filter(Objects::nonNull).distinct().sorted().collect(Collectors.joining(" · ")));
    }
}
