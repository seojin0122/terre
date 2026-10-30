package kr.terre.domain.assessment.model;

import java.util.ArrayList;
import java.util.List;

/** 화면에서 만든 칸의 식별자와 단순 다각형. 계산에 쓰는 실제 도심을 검증한다. */
public record HexCell(String id, List<List<Double>> ring, double lng, double lat, String wkt) {
    public static HexCell from(String id, List<List<Double>> input) {
        if (id == null || id.isBlank() || id.length() > 128 || input == null || input.size() < 3 || input.size() > 20) {
            throw invalid();
        }
        List<List<Double>> points = new ArrayList<>();
        for (var p : input) {
            if (p == null || p.size() < 2 || p.get(0) == null || p.get(1) == null
                    || !Double.isFinite(p.get(0)) || !Double.isFinite(p.get(1))
                    || p.get(0) < 123 || p.get(0) > 133 || p.get(1) < 32 || p.get(1) > 40) throw invalid();
            points.add(List.of(p.get(0), p.get(1)));
        }
        if (points.get(0).equals(points.get(points.size() - 1))) points.remove(points.size() - 1);
        if (points.size() < 3 || points.stream().distinct().count() != points.size()) throw invalid();
        int n = points.size();
        for (int i = 0; i < n; i++) {
            var a = points.get(i); var b = points.get((i + 1) % n); var c = points.get((i + 2) % n);
            // 이웃 변이 같은 선 위에서 되돌아가 겹치는 경우도 단순 다각형이 아니다.
            if (Math.abs(cross(a, b, c)) <= 1e-14
                    && (b.get(0) - a.get(0)) * (c.get(0) - b.get(0))
                    + (b.get(1) - a.get(1)) * (c.get(1) - b.get(1)) < 0) throw invalid();
        }
        for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) {
            if (j == i + 1 || (i == 0 && j == n - 1)) continue;
            if (intersects(points.get(i), points.get((i + 1) % n), points.get(j), points.get((j + 1) % n))) throw invalid();
        }
        // 작은 국내 도형의 소수 손실을 줄이려고 첫 꼭짓점을 원점으로 옮겨 도심을 계산한다.
        double ox = points.get(0).get(0), oy = points.get(0).get(1), area = 0, cx = 0, cy = 0;
        StringBuilder wkt = new StringBuilder("POLYGON((");
        for (int i = 0; i < n; i++) {
            var a = points.get(i); var b = points.get((i + 1) % n);
            double ax = a.get(0) - ox, ay = a.get(1) - oy, bx = b.get(0) - ox, by = b.get(1) - oy;
            double cross = ax * by - bx * ay;
            area += cross; cx += (ax + bx) * cross; cy += (ay + by) * cross;
            wkt.append(a.get(0)).append(' ').append(a.get(1)).append(',');
        }
        if (Math.abs(area) < 1e-14) throw invalid();
        wkt.append(ox).append(' ').append(oy).append("))");
        return new HexCell(id, List.copyOf(points), ox + cx / (3 * area), oy + cy / (3 * area), wkt.toString());
    }

    public void requireNear(double siteLat, double siteLng, double radiusKm) {
        double dLat = Math.toRadians(lat - siteLat), dLng = Math.toRadians(lng - siteLng);
        double h = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(Math.toRadians(siteLat))
                * Math.cos(Math.toRadians(lat)) * Math.pow(Math.sin(dLng / 2), 2);
        if (6371.0088 * 2 * Math.asin(Math.sqrt(Math.min(1, h))) > radiusKm + 2) {
            throw new HexInputException("사업장 둘레 범위를 벗어난 칸이 있습니다");
        }
    }

    private static double cross(List<Double> a, List<Double> b, List<Double> c) {
        return (b.get(0) - a.get(0)) * (c.get(1) - a.get(1)) - (b.get(1) - a.get(1)) * (c.get(0) - a.get(0));
    }
    private static boolean on(List<Double> a, List<Double> b, List<Double> p) {
        return Math.abs(cross(a, b, p)) <= 1e-14 && p.get(0) >= Math.min(a.get(0), b.get(0))
                && p.get(0) <= Math.max(a.get(0), b.get(0)) && p.get(1) >= Math.min(a.get(1), b.get(1))
                && p.get(1) <= Math.max(a.get(1), b.get(1));
    }
    private static boolean intersects(List<Double> a, List<Double> b, List<Double> c, List<Double> d) {
        return cross(a, b, c) * cross(a, b, d) < 0 && cross(c, d, a) * cross(c, d, b) < 0
                || on(a, b, c) || on(a, b, d) || on(c, d, a) || on(c, d, b);
    }
    private static HexInputException invalid() { return new HexInputException("칸 번호와 유효한 국내 다각형 경계를 확인해 주세요"); }
}
