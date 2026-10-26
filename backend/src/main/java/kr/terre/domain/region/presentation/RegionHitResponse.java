package kr.terre.domain.region.presentation;

import java.util.List;
import kr.terre.domain.region.model.Region;

public record RegionHitResponse(String code,String name,String fullName,String level,List<Double> bbox) {
    public static RegionHitResponse from(Region r) {
        return new RegionHitResponse(r.code(),r.name(),r.fullName(),r.level().name(),r.bbox());
    }
}
