package kr.terre.domain.region.model;

import java.util.List;

public record Region(String code, String name, String fullName, RegionLevel level, String parentCode,
                     List<Double> bbox, String source) {
    public Region { bbox = List.copyOf(bbox); }
}
