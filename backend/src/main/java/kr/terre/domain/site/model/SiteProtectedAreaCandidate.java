package kr.terre.domain.site.model;

/** 사업장 대표점과 부지 경계에서 본 보호지역 후보. 두 공간 판단은 별도로 전달받는다. */
public record SiteProtectedAreaCandidate(long id, String kind, double pointDistanceM,
        boolean pointInside, boolean boundaryIntersects) {

    /** 대표점 내부 또는 부지 경계 교차로 정한 내부 여부다. */
    public boolean inside() {
        // 1) 대표점이 안에 있거나 부지 경계가 지정과 교차하면 내부로 표시한다.
        return pointInside || boundaryIntersects;
    }

    /** 응답에 실을 실제 대표점 거리(m)다. 내부 여부로 0을 만들지 않는다. */
    public double distanceM() {
        // 1) 내부 판정과 관계없이 전달받은 대표점 거리를 그대로 돌려준다.
        return pointDistanceM;
    }

    /** 대표점 거리가 지정한 원의 반경 안에 있는지 확인한다. */
    public boolean inRadius(int radiusM) {
        // 1) 부지 경계 교차 여부를 섞지 않고 대표점 거리만 반경과 비교한다.
        return pointDistanceM <= radiusM;
    }

    /** 국립공원 3km 참고 버퍼를 실제 지정 보호지역과 구분한다. */
    public boolean designated() {
        // 1) 국립공원 3km 참고 버퍼만 지정 보호지역 건수에서 제외한다.
        return !"NATIONAL_PARK_3KM".equals(kind);
    }
}
