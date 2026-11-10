package kr.terre.domain.site.application;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.species.application.NearbySpeciesService;
import kr.terre.domain.species.model.NearbySpeciesSummary;
import kr.terre.domain.site.model.AreaHit;
import kr.terre.domain.site.model.AreaLayerSummary;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteNearbyRadii;
import kr.terre.domain.site.model.SiteNearbySpatialRepository;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 사업장 소유권과 공개 반경을 확인해 주변 공간·보호종 집계를 조립하는 application 진입점이다. */
@Service
@RequiredArgsConstructor
public class SiteNearbyService {

    // 사업장 존재와 기업 소유 여부를 확인할 저장소 포트다.
    private final SiteRepository siteRepository;
    private final SiteNearbyRadiiLoader radiiLoader;
    private final SiteNearbySpatialRepository spatialRepository;
    private final NearbySpeciesService speciesService;

    /** 직원은 고객 사업장을 조회하고 기업 담당자는 자기 기업 사업장만 조회한다. */
    @RequireRole({MemberRole.CORP, MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SiteNearbyView nearby(Actor actor, long siteId) {
        // 1~2) 사업장을 찾고, 요청한 사람이 볼 수 있는지 확인한다(진단과 같은 규칙, SiteVisibility).
        Site site = SiteVisibility.find(siteRepository, actor, siteId);
        // 3) 이번 요청에 적용할 분석 원·민감 판정 원·보호종 최소 공개 반경을 읽는다.
        SiteNearbyRadii radii = radiiLoader.load();
        // 4) 대표점 최대 원 또는 부지와 교차한 공개 보호지역 후보를 읽는다.
        List<AreaHit> hits = spatialRepository.protectedAreas(site, radii.radiiM());
        // 5) 공개 자료 유무와 참고 버퍼 제외 합집합 면적을 별도로 읽는다.
        AreaLayerSummary layers = spatialRepository.areaLayerSummary(site, radii.radiiM());
        // 6) 국립공원 3km 참고 버퍼는 실제 지정 목록에서 제외한다.
        List<AreaHit> designated = hits.stream().filter(hit -> hit.candidate().designated()).toList();
        // 7) 공개 지정 후보의 내부 여부·대표점 거리·반경별 면적을 응답용 값으로 옮긴다.
        List<SiteNearbyView.Area> protectedAreas = designated.stream().map(this::toArea).toList();
        // 8) 참고 버퍼도 관리자가 민감으로 지정했으면 내/근접 판정에 포함한다.
        List<SiteNearbyView.Area> sensitiveAreas = hits.stream().filter(AreaHit::sensitiveArea)
                .map(this::toArea).toList();
        // 9) 최소 공개 반경 이상인 원만 보호종 조회 대상으로 남긴다.
        List<Integer> visibleRadiiM = radii.radiiM().stream()
                .filter(radiusM -> radiusM >= radii.speciesMinRadiusM()).toList();
        // 10) 표시할 원이 없어도 자료 존재 여부는 읽되, 공개되지 않는 반경 값은 결과에서 버린다.
        List<Integer> queriedRadiiM = visibleRadiiM.isEmpty()
                ? List.of(radii.speciesMinRadiusM()) : visibleRadiiM;
        // 11) 종 도메인의 공개 서비스를 통해 모든 프로젝트 관측의 고유종 집계만 받는다.
        NearbySpeciesSummary species = speciesService.summarize(site.lat(), site.lng(), queriedRadiiM);
        // 12) 요청 설정에서 실제로 공개 허용된 반경의 집계만 응답 값으로 변환한다.
        List<SiteNearbyView.SpeciesCount> speciesCounts = species.counts().stream()
                .filter(count -> visibleRadiiM.contains(count.radiusM()))
                .map(count -> new SiteNearbyView.SpeciesCount(count.radiusM(), count.total(),
                        count.grade1(), count.grade2()))
                .toList();
        // 13) 공개 지정 자료의 출처를 입력 순서대로 중복 없이 모은다. 참고 버퍼는 지정 목록이 아니라 빠진다.
        Set<String> sources = designated.stream().map(AreaHit::source)
                .filter(source -> source != null && !source.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        // 14) 위치가 있는 관측 자료가 있으면, 종별 원본 대신 기업 프로젝트 관측이라는 자료원만 더한다.
        if (species.datasetPresent()) {
            sources.add("기업 프로젝트 관측");
        }
        // 15) 원·목록·합집합 면적·자료 존재 여부를 같은 응답 모델에 담는다.
        return new SiteNearbyView(site.id(), radii.radiiM(), radii.coreRadiusM(),
                protectedAreas, sensitiveAreas, layers.protectedUnionM2(), speciesCounts,
                radii.speciesMinRadiusM(), List.copyOf(sources), layers.protectedLayer(),
                layers.sensitiveLayer(), species.datasetPresent());
    }

    /** 공개 지정 한 건의 공간 결과를 응답용 값으로 옮긴다. */
    private SiteNearbyView.Area toArea(AreaHit hit) {
        // 1) 실제 대표점 거리와 부지 교차 내부 여부를 서로 덮어쓰지 않고 전달한다.
        return new SiteNearbyView.Area(hit.candidate().id(), hit.candidate().kind(), hit.kindName(),
                hit.name(), hit.candidate().distanceM(), hit.candidate().inside(),
                hit.overlapM2(), hit.source());
    }
}
