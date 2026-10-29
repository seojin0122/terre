package kr.terre.domain.site.application;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.species.application.NearbySpeciesService;
import kr.terre.domain.species.model.NearbySpeciesSummary;
import kr.terre.domain.site.model.AreaHit;
import kr.terre.domain.site.model.AreaLayerSummary;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteNearbyRadii;
import kr.terre.domain.site.model.SiteNearbySpatialRepository;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireOrg;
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

    /** 기업 담당자와 소속 기업을 먼저 확인하고, 없는 사업장과 타 기업 사업장을 같은 404로 거절한다. */
    @RequireRole(MemberRole.CORP)
    @RequireOrg
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SiteNearbyView nearby(Actor actor, long siteId) {
        // 1) 번호로 사업장을 찾는다. 없으면 빈 Optional이 오며 SITE_NOT_FOUND로 거절한다.
        Site site = siteRepository.findById(siteId)
                .orElseThrow(() -> new CustomException(ErrorCode.SITE_NOT_FOUND));
        // 2) 기업 번호가 없거나 다르면 같은 오류로 거절한다. null은 먼저 걸러 숫자로 풀 때의 500 오류를 막는다.
        if (actor.orgId() == null || site.orgId() != actor.orgId()) {
            // 2-1) 예: 사업장 기업 9, 요청자 기업 3이면 SITE_NOT_FOUND를 던진다.
            throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        }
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
        // 8) 민감 지정만 따로 골라 프론트의 내/근접 판정 목록에 전달한다.
        List<SiteNearbyView.Area> sensitiveAreas = designated.stream().filter(AreaHit::sensitiveArea)
                .map(this::toArea).toList();
        // 9) 최소 공개 반경 이상인 원만 보호종 조회 대상으로 남긴다.
        List<Integer> visibleRadiiM = radii.radiiM().stream()
                .filter(radiusM -> radiusM >= radii.speciesMinRadiusM()).toList();
        // 10) 표시할 원이 없어도 자료 존재 여부는 읽되, 공개되지 않는 반경 값은 결과에서 버린다.
        List<Integer> queriedRadiiM = visibleRadiiM.isEmpty()
                ? List.of(radii.speciesMinRadiusM()) : visibleRadiiM;
        // 11) 종 도메인의 공개 서비스를 통해 소유 기업 관측의 고유종 집계만 받는다.
        NearbySpeciesSummary species = speciesService.summarize(site.orgId(), site.lat(), site.lng(), queriedRadiiM);
        // 12) 요청 설정에서 실제로 공개 허용된 반경의 집계만 응답 값으로 변환한다.
        List<SiteNearbyView.SpeciesCount> speciesCounts = species.counts().stream()
                .filter(count -> visibleRadiiM.contains(count.radiusM()))
                .map(count -> new SiteNearbyView.SpeciesCount(count.radiusM(), count.total(),
                        count.grade1(), count.grade2()))
                .toList();
        // 13) 실제 공개 지정 출처를 입력 순서대로 중복 없이 모은다.
        Set<String> sources = new LinkedHashSet<>();
        // 14) 참고 버퍼 출처가 목록에 들어오지 않도록 지정 후보만 순회한다.
        for (AreaHit area : designated) {
            // 15) 빈 출처가 아니면 공개된 지정 자료의 출처를 남긴다.
            if (area.source() != null && !area.source().isBlank()) {
                // 16) 같은 출처는 집합에서 자동으로 한 번만 남는다.
                sources.add(area.source());
            }
        }
        // 17) 기업 관측 자료가 있으면 보호종 집계의 자료원도 표시한다.
        if (species.datasetPresent()) {
            // 18) 종별 원본 정보 대신 기업 프로젝트 관측이라는 자료원만 추가한다.
            sources.add("기업 프로젝트 관측");
        }
        // 19) 원·목록·합집합 면적·자료 존재 여부를 같은 응답 모델에 담는다.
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
