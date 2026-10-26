package kr.terre.domain.region.model;

import java.util.List;

public interface RegionRepository {
    List<Region> search(String query);
    List<Region> children(String parentCode);
    List<Region> find(List<String> codes);
    RegionGeometry geometry(List<String> codes);
    ProtectedSummary protectedAreas(List<String> codes);
}
