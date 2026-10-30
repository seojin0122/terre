package kr.terre.domain.region.model;

import java.util.List;
import java.util.Optional;

public interface RegionReferenceRepository {
    Optional<RegionHierarchy> locate(double lat, double lng);
    List<RegionHierarchy> hierarchies(List<String> regionCodes);
}
