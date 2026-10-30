package kr.terre.domain.assessment.model;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** 거리와 공개 격자 설정은 요청마다 읽으며 잘못된 운영값을 조용히 0으로 바꾸지 않는다. */
public record HexSettings(int resolution, double speciesGridKm, double nearKm, double radiusKm, List<Double> bandsKm,
                          int firstMin, int checkMin, int noLocationFirstMin, int noLocationCheckMin) {
    public static HexSettings from(Map<String, String> values) {
        try {
            double resolution = number(values, "hex.resolution");
            double grid = number(values, "hex.species_grid_km"), near = number(values, "hex.near_km");
            double radius = number(values, "hex.radius_km");
            List<Double> bands = Arrays.stream(values.get("hex.distance_bands_km").split(","))
                    .filter(s -> !s.isBlank()).map(s -> Double.parseDouble(s.trim())).filter(v -> v > 0).sorted().distinct().toList();
            if (bands.stream().anyMatch(v -> !Double.isFinite(v)) || resolution != Math.rint(resolution)
                    || resolution < 0 || resolution > 15 || grid <= 0 || near <= 0 || radius <= 0) throw new IllegalArgumentException();
            return new HexSettings((int) resolution, grid, near, radius, bands.isEmpty() ? List.of(near) : bands,
                    integer(values, "priority.first_min"), integer(values, "priority.check_min"),
                    integer(values, "priority.no_location.first_min"), integer(values, "priority.no_location.check_min"));
        } catch (RuntimeException ex) { throw new IllegalStateException("육각 지도 설정을 확인해 주세요", ex); }
    }
    private static double number(Map<String, String> v, String key) {
        double n = Double.parseDouble(v.get(key));
        if (!Double.isFinite(n)) throw new IllegalArgumentException(key);
        return n;
    }
    private static int integer(Map<String, String> v, String key) {
        double n = number(v, key);
        if (n < 0 || n > Integer.MAX_VALUE || n != Math.rint(n)) throw new IllegalArgumentException(key);
        return (int) n;
    }
    public double reachM() { return Math.max(nearKm, bandsKm.get(bandsKm.size() - 1)) * 1000; }
}
