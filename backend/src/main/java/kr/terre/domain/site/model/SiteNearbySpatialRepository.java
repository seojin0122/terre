package kr.terre.domain.site.model;

import java.util.List;

/** 사업장 대표점 반경과 부지 경계를 함께 고려해 보호지역 후보를 읽는 포트다. */
public interface SiteNearbySpatialRepository {

    /** 가장 큰 대표점 반경 안이거나 사업장 부지와 교차하는 보호지역 후보를 돌려준다. */
    List<AreaHit> protectedAreas(Site site, List<Integer> radiiM);

    /** 공개 자료 유무와 참고 버퍼를 제외한 반경별 지정 합집합 면적을 돌려준다. */
    AreaLayerSummary areaLayerSummary(Site site, List<Integer> radiiM);
}
