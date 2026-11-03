package kr.terre.domain.site.application;

import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.site.model.IndustryCatalog;
import kr.terre.domain.site.model.Site;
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
        return new IndustryProfile(site.id(), site.industryCode(), energySource);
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

    public record Point(long id, double lat, double lng) {}

    /** 업종코드(KSIC)와 발전원 코드(없으면 null)만 담은 공개 조회 결과. */
    public record IndustryProfile(long id, String industryCode, String energySource) {}
}
