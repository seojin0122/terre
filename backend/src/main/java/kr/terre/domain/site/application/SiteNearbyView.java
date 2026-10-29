package kr.terre.domain.site.application;

import java.util.List;
import java.util.Map;

/** 주변 조회 서비스가 전달하는 값. 계산 · 설정 · 접근 범위 결정은 후속 application 작업에서 맡는다. */
public record SiteNearbyView(long siteId, List<Integer> radiiM, int coreRadiusM,
        List<Area> protectedAreas, List<Area> sensitiveAreas, Map<Integer, Double> protectedUnionM2,
        List<SpeciesCount> species, int speciesMinRadiusM, List<String> sources,
        boolean protectedLayer, boolean sensitiveLayer, boolean speciesLayer) {

    /** 공개 보호지역 한 지정과 반경별 교차 면적. 거리 단위는 m, 면적 단위는 m²다. */
    public record Area(long id, String kind, String kindName, String name, double distanceM, boolean inside,
            Map<Integer, Double> overlapM2, String source) {}

    /** 허용된 반경에 대한 고유 보호종 수만 전달하며 종별 위치 · 거리 · 관측 횟수는 담지 않는다. */
    public record SpeciesCount(int radiusM, long total, long grade1, long grade2) {}
}
