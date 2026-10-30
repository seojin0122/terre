package kr.terre.domain.assessment.model;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 공간 자료와 저장된 진단을 읽는 포트. 이 지도는 진단이나 사업장 입력을 변경하지 않는다. */
public interface HexMapRepository {
    Map<String, String> settings();
    Context context(long siteId);
    Layers layers();
    Map<String, Geo> cells(List<HexCell> cells, double reachM);
    Map<Square, List<List<Double>>> speciesSquares(Set<Square> squares, double gridM);

    record Layers(boolean protectedLayer, boolean speciesLayer) {}
    record Geo(double x, double y, Double nearestM) {}
    record Square(long gx, long gy) {
        public static Square of(double x, double y, double gridM) {
            return new Square((long) Math.floor(x / gridM), (long) Math.floor(y / gridM));
        }
    }
    record Pressure(String code, String name, String level, String levelLabel, Integer score) {}
    record Context(Long assessmentId, List<Pressure> pressures, Map<String, Integer> levelScores,
                   Map<String, Integer> locationScores, Map<String, Map<String, String>> matrix) {
        public static Context empty() { return new Context(null, List.of(), Map.of(), Map.of(), Map.of()); }
    }
}
