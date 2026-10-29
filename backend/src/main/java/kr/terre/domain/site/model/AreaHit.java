package kr.terre.domain.site.model;

import java.util.Map;

/** 공간 조회가 돌려주는 보호지역 한 건과 반경별 교차 면적(㎡)이다. */
public record AreaHit(SiteProtectedAreaCandidate candidate, String kindName, String name,
        boolean sensitiveArea, String source, Map<Integer, Double> overlapM2) {
}
