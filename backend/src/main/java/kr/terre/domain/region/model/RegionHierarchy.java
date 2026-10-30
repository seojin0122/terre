package kr.terre.domain.region.model;

/** 한 행정동과 기준표의 실제 부모 관계. 이름이나 코드 앞자리로 상위 구역을 추측하지 않는다. */
public record RegionHierarchy(String regionCode, String regionName, String sidoCode, String sidoName,
                              String sggCode, String sggName) {
}
