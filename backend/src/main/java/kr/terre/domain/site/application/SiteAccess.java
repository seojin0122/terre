package kr.terre.domain.site.application;

import java.math.BigDecimal;
import java.util.List;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.model.AreaHit;
import kr.terre.domain.site.model.IndustryCatalog;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteNearbySpatialRepository;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 다른 도메인이 사업장 내부 모델 대신, 소유권이 확인된 범위(대표점·업종코드·발전원)만 좁게 읽는 공개 경계다. */
@Service
@RequiredArgsConstructor
public class SiteAccess {
    private final SiteRepository sites;
    private final IndustryCatalog industries;
    private final SiteNearbySpatialRepository nearbySpatial;

    public Point readPoint(Actor actor, long id) {
        var site = findOwned(actor, id);
        return new Point(site.id(), site.lat(), site.lng());
    }

    /**
     * 압력 계산 등 다른 도메인이 업종코드·발전원만 필요할 때 쓰는 공개 경계. 소유권 확인은 readPoint 와 같다.
     *
     * @param actor 지금 요청한 사람(역할·소속 기업). CORP 면 자기 기업 사업장인지 확인한다.
     * @param id    사업장 번호. 다른 기업 사업장이거나 없으면 404.
     * @return 사업장의 업종코드(KSIC)·발전원 코드(없으면 null)
     */
    public IndustryProfile industryProfile(Actor actor, long id) {
        var site = findOwned(actor, id);
        // 업종의 발전원 처리 방식(auto/select/none)에 따라 실제로 쓸 발전원을 고른다. auto 는 업종의
        // 자동 발전원을, select 는 사업장이 고른 값을, 그 외(none)는 사업장에 예전 값이 남아 있어도 쓰지 않는다.
        var mode = industries.energyModeOf(site.industryCode());
        String energySource = switch (mode) {
            case AUTO -> industries.energySourceOf(site.industryCode()).orElse(null);
            case SELECT -> site.energySource();
            case NONE -> null;
        };
        long inputRevision = sites.inputRevisionOf(id).orElse(0L);
        return new IndustryProfile(site.id(), site.industryCode(), energySource, inputRevision);
    }

    /**
     * 업종코드(KSIC)만 좁게 읽는다. industryProfile 과 달리 업종의 발전원 처리 방식을 조회하지 않아서,
     * 업종을 선택하지 않았거나(null) 등록되지 않은 코드여도 예외 없이 그대로 돌려준다 — 업종 유효성을
     * 미리 검사해야 하는 호출(예: 진단 저장 전 사전조건)이 industryProfile 보다 먼저 쓴다.
     *
     * @param actor 지금 요청한 사람(역할·소속 기업)
     * @param id    사업장 번호. 다른 기업 사업장이거나 없으면 404.
     * @return 사업장의 업종코드(KSIC). 선택하지 않았으면 null.
     */
    public String industryCodeOf(Actor actor, long id) {
        return findOwned(actor, id).industryCode();
    }

    /**
     * 지금 사업장의 입력 변경 번호(input_revision)만 좁게 읽는다. 과거 진단이 지금 입력과 같은지 비교하는
     * 조회(latest)가, 업종이 바뀌거나 지워져도(energyModeOf 가 거절할 수 있는 상태라도) 깨지지 않게 쓴다.
     *
     * @param actor 지금 요청한 사람(역할·소속 기업)
     * @param id    사업장 번호. 다른 기업 사업장이거나 없으면 404.
     * @return 지금 사업장의 입력 변경 번호. 아직 한 번도 바뀐 적 없으면 0.
     */
    public long inputRevisionOf(Actor actor, long id) {
        findOwned(actor, id);
        return sites.inputRevisionOf(id).orElse(0L);
    }

    /**
     * 진단 저장 때 입력 스냅샷(summary.industry 와 별개로, 그때 입력한 사업 활동 정보)에 담을 사업장 입력
     * 전체를 좁게 읽는다. 소유권 확인은 readPoint 와 같다.
     *
     * @param actor 지금 요청한 사람(역할·소속 기업)
     * @param id    사업장 번호. 다른 기업 사업장이거나 없으면 404.
     * @return 면적·공정·규모·원료·활동 설명·지역코드를 담은 입력 스냅샷
     */
    public SiteInputSnapshot inputSnapshot(Actor actor, long id) {
        var site = findOwned(actor, id);
        return new SiteInputSnapshot(site.areaHa(), site.processText(), site.scaleText(),
                site.materialText(), site.activityNote(), site.regionCode());
    }

    /**
     * 다른 도메인이 응답에 보여줄 사업장 식별 정보(번호·소속 기업·이름)만 좁게 읽는다. 소유권 확인은
     * readPoint 와 같다 — 직원(CONSULTANT/ADMIN)의 actor.orgId 는 null 일 수 있어, 대상 사업장 자신의
     * orgId 를 그대로 돌려준다(요청자 소속이 아니라 "이 사업장이 어느 기업 것인지"를 담는다).
     *
     * @param actor 지금 요청한 사람(역할·소속 기업)
     * @param id    사업장 번호. 다른 기업 사업장이거나 없으면 404.
     * @return 사업장 번호·소속 기업 번호·이름
     */
    public SiteHeader headerOf(Actor actor, long id) {
        var site = findOwned(actor, id);
        return new SiteHeader(site.id(), site.orgId(), site.name());
    }

    /**
     * 위치 민감도 판정(HexMapRules.location)에 쓸 사실만 좁게 돌려준다. 소유권 확인은 readPoint 와 같다.
     * "연관없음"(sensitiveArea=false) 보호지역은 빼고, "연관있음" 보호지역 중 가장 가까운 거리만 남긴다.
     * 대표점이 보호지역 내부(또는 부지 경계 교차)면 거리를 0으로 본다.
     *
     * @param actor  지금 요청한 사람(역할·소속 기업)
     * @param id     사업장 번호
     * @param reachM 보호지역을 찾을 반경(m)
     * @return 가장 가까운 "연관있음" 보호지역까지 거리(없으면 null)와 보호지역 자료 유무
     */
    public LocationFacts locationFacts(Actor actor, long id, int reachM) {
        var site = findOwned(actor, id);
        var radii = List.of(reachM);
        var summary = nearbySpatial.areaLayerSummary(site, radii);
        var hits = nearbySpatial.protectedAreas(site, radii);
        Double nearest = hits.stream()
                .filter(AreaHit::sensitiveArea)
                .map(hit -> hit.candidate().inside() ? 0d : hit.candidate().distanceM())
                .min(Double::compare)
                .orElse(null);
        List<NearbySensitiveArea> sensitive = hits.stream().filter(AreaHit::sensitiveArea)
                .sorted(java.util.Comparator.comparingDouble(hit -> hit.candidate().distanceM()))
                .map(hit -> new NearbySensitiveArea(hit.candidate().kind(), hit.kindName(), hit.name(),
                        hit.candidate().distanceM(), hit.candidate().inside())).toList();
        int designatedCount = (int) hits.stream().filter(AreaHit::sensitiveArea)
                .filter(hit -> hit.candidate().designated() && hit.candidate().inRadius(reachM)).count();
        return new LocationFacts(nearest, summary.sensitiveLayer(),
                hits.stream().filter(AreaHit::sensitiveArea).anyMatch(hit -> hit.candidate().inside()),
                designatedCount, sensitive);
    }

    /**
     * 최근 진단 기준 위치 민감도·확인 우선 그룹별 이슈 수(사업장 목록 정렬·표시용 캐시)를 갱신한다.
     * 소유권 확인은 readPoint 와 같다. 사업장 입력 자체가 바뀐 게 아니므로 input_revision 은 안 올라간다.
     *
     * @param actor         지금 요청한 사람(역할·소속 기업)
     * @param id            사업장 번호. 다른 기업 사업장이거나 없으면 404.
     * @param locationLevel 위치 민감도(HIGH/MID/ND)
     * @param priorityFirst 우선 확인(FIRST) 이슈 수
     * @param priorityCheck 확인(CHECK) 이슈 수
     * @param priorityRef   참고(REFERENCE) 이슈 수
     */
    public void recordDiagnosisSummary(Actor actor, long id, String locationLevel, int priorityFirst,
            int priorityCheck, int priorityRef) {
        findOwned(actor, id);
        sites.updateDiagnosisSummary(id, locationLevel, priorityFirst, priorityCheck, priorityRef);
    }

    /** 사업장을 읽고 소유권(다른 기업 데이터면 404)까지 확인한 뒤 돌려준다. readPoint·industryProfile 이 같이 쓴다. */
    private Site findOwned(Actor actor, long id) {
        var site = sites.findById(id).orElseThrow(() -> new CustomException(ErrorCode.SITE_NOT_FOUND));
        if (actor.role() == MemberRole.CORP && (actor.orgId() == null || site.orgId() != actor.orgId())) {
            throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        }
        return site;
    }

    /** 사업장이 그 기업 것인지. 없는 번호 · 지운 사업장 · 다른 기업의 사업장이면 false 다(근거 입력이 사업장 소유를 확인할 때 쓴다). */
    public boolean belongsToOrg(long siteId, long orgId) {
        return sites.findById(siteId).filter(site -> site.orgId() == orgId).isPresent();
    }

    /**
     * 사업장의 기업 번호만 좁게 읽는다. 소유권 확인은 readPoint 와 같다. 컨설턴트 · 관리자는 자기 기업과 무관한
     * 사업장도 다룰 수 있어(findOwned 가 CORP 만 소유권을 본다), 그 사업장이 실제로 속한 기업을 알아야 할 때 쓴다
     * (예: 진단 저장 때 자동 근거를 그 사업장의 기업 몫으로 쓰려면 actor.orgId() 대신 이 값이 필요하다).
     *
     * @param actor 지금 요청한 사람(역할·소속 기업)
     * @param id    사업장 번호. 다른 기업 사업장이거나 없으면 404.
     * @return 사업장이 속한 기업 번호
     */
    public long orgIdOf(Actor actor, long id) {
        return findOwned(actor, id).orgId();
    }

    /**
     * 한 기업(orgId)의 사업장 번호·이름만 좁게 돌려준다. belongsToOrg 와 같은 성격이라 Actor 를 받지 않는다 —
     * 호출자(report 도메인의 조회 서비스 등)가 이미 Actor 로 orgId 를 정했다고 보고, 여기서는 소유권(다른
     * 기업인지)을 다시 확인하지 않는다.
     *
     * @param orgId 기업 번호
     * @return 그 기업의 사업장 목록(저장소가 준 순서 그대로). 없으면 빈 목록.
     */
    public List<SiteRef> sitesOf(long orgId) {
        // 1) 저장소에서 그 기업의 사업장 전체를 읽는다(지운 사업장은 저장소가 이미 걸러 준다).
        var found = sites.findAllByOrgId(orgId);
        // 2) 사업장마다 번호·이름만 꺼내 SiteRef 로 옮긴다. 저장소가 준 순서를 그대로 유지한다(map 은 순서를 바꾸지 않는다).
        return found.stream().map(site -> new SiteRef(site.id(), site.name())).toList();
    }

    /** 내보내는 시점의 사업장 입력만 고정한다. 직원도 같은 소유권 경계를 쓰며 진단 결과는 계산하지 않는다. */
    public ExportProfile exportProfile(Actor actor, long id) {
        var site = findOwned(actor, id);
        List<List<List<List<Double>>>> boundary = site.boundary() == null ? null
                : site.boundary().polygons().stream().map(polygon -> polygon.stream()
                        .map(ring -> ring.stream().map(point -> List.of(point.lng(), point.lat())).toList()).toList()).toList();
        return new ExportProfile(site.id(), site.orgId(), site.name(), site.industryCode(), site.energySource(),
                site.areaHa(), site.processText(), site.scaleText(), site.materialText(), site.activityNote(),
                site.regionCode(), site.lat(), site.lng(), boundary);
    }

    public record ExportProfile(long id, long orgId, String name, String industryCode, String energySource,
            BigDecimal areaHa, String processText, String scaleText, String materialText, String activityNote,
            String regionCode, double lat, double lng, List<List<List<List<Double>>>> boundary) {}

    public record Point(long id, double lat, double lng) {}

    /** 사업장 식별 정보(번호·소속 기업 번호·이름). 응답에 사업장 헤더를 보여줄 때 쓴다. */
    public record SiteHeader(long id, long orgId, String name) {}

    /** 한 기업의 사업장 번호·이름만 담은 공개 조회 결과(report 도메인이 기업 전체 충족 판정에 쓴다). */
    public record SiteRef(long id, String name) {}

    /** 업종코드(KSIC)·발전원 코드(없으면 null)·지금 입력 변경 번호(input_revision)를 담은 공개 조회 결과. */
    public record IndustryProfile(long id, String industryCode, String energySource, long inputRevision) {}

    /** 가장 가까운 "연관있음" 보호지역까지 거리(없으면 null)와 보호지역 자료 유무. */
    public record LocationFacts(Double nearestSensitiveAreaM, boolean protectedLayerAvailable,
            Boolean insideSensitive, Integer protectedWithinCore, List<NearbySensitiveArea> nearest) {
        public LocationFacts { nearest = nearest == null ? List.of() : List.copyOf(nearest); }
        public LocationFacts(Double nearestSensitiveAreaM, boolean protectedLayerAvailable) {
            this(nearestSensitiveAreaM, protectedLayerAvailable, null, null, List.of());
        }
    }

    /** 공개 보호지역의 진단 당시 이름·거리만 담는다. 관측종 위치는 포함하지 않는다. */
    public record NearbySensitiveArea(String kind, String kindName, String name, double distanceM, boolean inside) {}

    /** 사업장이 입력한 사업 활동 정보(면적·공정·규모·원료·활동 설명·지역코드). 진단 입력 스냅샷에 쓴다. */
    public record SiteInputSnapshot(BigDecimal areaHa, String processText, String scaleText,
            String materialText, String activityNote, String regionCode) {}
}
