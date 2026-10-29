package kr.terre.domain.species.model;

import java.util.List;

/** 기업 프로젝트 관측을 대표점 반경별 고유 보호종 수로 집계하는 포트다. */
public interface NearbySpeciesRepository {

    /** 지정한 기업 자료만 읽고 요청받은 공개 반경의 집계만 돌려준다. */
    NearbySpeciesSummary summarize(long orgId, double lat, double lng, List<Integer> radiiM);
}
