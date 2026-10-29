package kr.terre.domain.site.model;

import java.util.Map;

/** 공개 보호지역 자료 유무와 대표점 원별 실제 지정 도형의 합집합 면적(㎡)이다. */
public record AreaLayerSummary(boolean protectedLayer, boolean sensitiveLayer,
        Map<Integer, Double> protectedUnionM2) {
}
