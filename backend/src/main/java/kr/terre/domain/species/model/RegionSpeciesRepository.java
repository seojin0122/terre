package kr.terre.domain.species.model;

import java.util.List;

public interface RegionSpeciesRepository {
    /** 원본 프로젝트 권한과 분리된 공통 지역 집계만 조회한다. */
    RegionSpecies.Observations find(List<String> codes);
}
