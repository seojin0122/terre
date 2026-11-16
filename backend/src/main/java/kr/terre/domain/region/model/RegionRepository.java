package kr.terre.domain.region.model;

import java.util.List;

public interface RegionRepository {
    List<Region> search(List<String> words);
    List<Region> children(String parentCode);
    List<Region> find(List<String> codes);
    RegionGeometry geometry(List<String> codes);
    /**
     * 선택 지역의 보호지역 목록과 합계.
     * @param overlapping 고른 지역끼리 겹치는지({@link RegionGeometry#overlapping()}). 겹치면 읍면동 값을 더할 수 없어 원래 계산으로 답한다.
     */
    ProtectedSummary protectedAreas(List<String> codes, boolean overlapping);
}
