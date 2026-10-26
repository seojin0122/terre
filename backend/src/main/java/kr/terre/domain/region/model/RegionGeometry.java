package kr.terre.domain.region.model;

import java.util.List;

/** 합집합의 면적·대표점. 내부가 겹친 지역은 고도 격자 중복을 제거할 수 없어 별도 표시한다. */
public record RegionGeometry(double areaKm2, List<Double> bbox, List<Double> center, boolean overlapping) {
    public RegionGeometry { bbox = List.copyOf(bbox); center = List.copyOf(center); }
}
