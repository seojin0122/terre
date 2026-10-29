package kr.terre.domain.site.presentation;

import java.util.List;
import java.util.Map;
import kr.terre.domain.site.application.SiteNearbyView;

/** frontend/src/lib/api.ts의 SiteNearby와 같은 JSON 이름을 사용하는 응답 전용 값이다. */
public record SiteNearbyResponse(long siteId, List<Integer> radiiM, int coreRadiusM,
        List<Area> protectedAreas, List<Area> sensitiveAreas, Map<Integer, Double> protectedUnionM2,
        List<SpeciesCount> species, int speciesMinRadiusM, List<String> sources,
        boolean protectedLayer, boolean sensitiveLayer, boolean speciesLayer) {

    /** 거리(m)와 교차 면적(m²)을 그대로 표시하며 반경 정수 키는 JSON에서 문자열이 된다. */
    public record Area(long id, String kind, String kindName, String name, double distanceM, boolean inside,
            Map<Integer, Double> overlapM2, String source) {

        /** 서비스가 고른 지정의 여덟 공개 필드만 응답으로 옮긴다. */
        private static Area from(SiteNearbyView.Area area) {
            // 1) 거리 · 면적 · 유형을 다시 계산하지 않고 서비스 값과 단위를 그대로 유지한다.
            return new Area(area.id(), area.kind(), area.kindName(), area.name(), area.distanceM(), area.inside(),
                    area.overlapM2(), area.source());
        }
    }

    /** 종별 원본 대신 허용된 반경의 고유종 집계만 응답한다. */
    public record SpeciesCount(int radiusM, long total, long grade1, long grade2) {

        /** 서비스가 이미 공개 범위를 적용한 네 집계 필드만 응답으로 옮긴다. */
        private static SpeciesCount from(SiteNearbyView.SpeciesCount count) {
            // 1) 종별 위치 · 거리 · 관측 횟수를 추가하지 않고 반경별 고유종 수만 유지한다.
            return new SpeciesCount(count.radiusM(), count.total(), count.grade1(), count.grade2());
        }
    }

    /** 서비스 조회값의 순서 · 단위 · 자료 존재 여부를 바꾸지 않고 응답 전용 값으로 옮긴다. */
    public static SiteNearbyResponse from(SiteNearbyView view) {
        // 1) 보호지역 목록의 순서를 유지하며 각 지정을 응답 전용 값으로 바꾼다.
        List<Area> protectedAreas = view.protectedAreas().stream().map(Area::from).toList();
        // 2) 민감지역 목록은 보호지역 목록과 섞지 않고 별도로 변환한다.
        List<Area> sensitiveAreas = view.sensitiveAreas().stream().map(Area::from).toList();
        // 3) 허용 반경 필터나 종 집계를 반복하지 않고 전달받은 집계 행만 변환한다.
        List<SpeciesCount> species = view.species().stream().map(SpeciesCount::from).toList();
        // 4) 열두 필드를 명시적으로 옮기며 반경 맵과 서로 독립된 세 자료 존재 표시도 그대로 보존한다.
        return new SiteNearbyResponse(view.siteId(), view.radiiM(), view.coreRadiusM(), protectedAreas, sensitiveAreas,
                view.protectedUnionM2(), species, view.speciesMinRadiusM(), view.sources(),
                view.protectedLayer(), view.sensitiveLayer(), view.speciesLayer());
    }
}
