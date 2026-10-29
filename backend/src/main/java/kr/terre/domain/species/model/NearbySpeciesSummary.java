package kr.terre.domain.species.model;

import java.util.List;

/** 기업 관측 자료 존재 여부와 허용된 반경별 고유 보호종 수만 담는다. */
public record NearbySpeciesSummary(boolean datasetPresent, List<Count> counts) {

    /** 같은 KTSN은 한 번만 센 I·II 등급 고유종 집계다. */
    public record Count(int radiusM, long total, long grade1, long grade2) {
    }
}
