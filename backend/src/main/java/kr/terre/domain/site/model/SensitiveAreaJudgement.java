package kr.terre.domain.site.model;

import java.util.List;

/** 민감지역 자료와 후보를 바탕으로 사업장의 내부 · 근접 여부를 나타낸다. */
    public record SensitiveAreaJudgement(Status status, int radiusM, Candidate area) {

    /** 판정에 사용한 공개 민감지역. 거리만으로 내부 여부를 추정하지 않는다. */
    public record Candidate(long id, String kind, String kindName, String name, double distanceM, boolean inside) {}

    /** 반경 안 해당 없음과 판정 자료 자체가 없음을 서로 구분한다. */
    //    실제 사업장·공간 자료로 내/근접/해당 없음/데이터 없음 사례를 확인하고 테스트 자료 버전과 사용 반경을 남긴다
    public enum Status {
        INSIDE,
        NEAR,
        OUTSIDE,
        NO_DATA
    }

    /** 상위 조회가 골라 준 민감지역 후보 중에서 판정 대상 하나를 고른다. */
    public static SensitiveAreaJudgement judge(boolean layerAvailable, int coreRadiusM, List<Candidate> candidates) {
        // 1) 판정 자료를 사용할 수 없으면 남아 있는 후보를 보지 않고 데이터 없음으로 끝낸다.
        if (!layerAvailable) {
            // 1-1) 대상 · 유형 · 거리를 만들지 않고, 실제 전달받은 판정 반경만 유지한다.
            return new SensitiveAreaJudgement(Status.NO_DATA, coreRadiusM, null);
        }
        // 2) 내부 후보가 없을 때 사용할 가장 가까운 근접 후보를 아직 찾지 않은 상태로 둔다.
        Candidate nearest = null;
        // 3) 정렬되지 않은 후보도 모두 살펴 내부 여부와 반경 안 최소거리를 확인한다.
        for (Candidate candidate : candidates) {
            // 3-1) 공간 조회가 내부라고 알려 준 후보는 거리 값이나 앞선 근접 후보보다 우선한다.
            if (candidate.inside()) {
                // 3-2) 내부 후보의 거리 · 유형을 그대로 보존하고 내부 판정으로 끝낸다.
                return new SensitiveAreaJudgement(Status.INSIDE, coreRadiusM, candidate);
            }
            // 3-3) 반경 경계값까지 포함하고, 이전 후보보다 가까울 때만 근접 대상을 바꾼다.
            if (candidate.distanceM() <= coreRadiusM
                    && (nearest == null || candidate.distanceM() < nearest.distanceM())) {
                // 3-4) 거리 0이어도 내부 표시가 false이면 내부로 추정하지 않고 근접 후보로만 남긴다.
                nearest = candidate;
            }
        }
        // 4) 반경 안 후보가 없으면 해당 없음, 있으면 가장 가까운 후보와 함께 근접으로 돌려준다.
        return new SensitiveAreaJudgement(nearest == null ? Status.OUTSIDE : Status.NEAR, coreRadiusM, nearest);
    }
}
