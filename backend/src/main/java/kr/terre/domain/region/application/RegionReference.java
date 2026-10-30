package kr.terre.domain.region.application;

import kr.terre.domain.region.model.RegionHierarchy;

/** 다른 업무에서 쓰는 행정동·시군구·시도의 조회 값. */
public record RegionReference(String regionCode, String regionName, String sidoCode, String sidoName,
                              String sggCode, String sggName) {
    static RegionReference from(RegionHierarchy value) {
        return new RegionReference(value.regionCode(), value.regionName(), value.sidoCode(), value.sidoName(),
                value.sggCode(), value.sggName());
    }
}
