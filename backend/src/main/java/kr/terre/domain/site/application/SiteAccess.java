package kr.terre.domain.site.application;

import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 다른 도메인이 사업장 내부 모델 대신 소유권이 확인된 대표점만 읽는 공개 경계다. */
@Service
@RequiredArgsConstructor
public class SiteAccess {
    private final SiteRepository sites;

    public Point readPoint(Actor actor, long id) {
        var site = sites.findById(id).orElseThrow(() -> new CustomException(ErrorCode.SITE_NOT_FOUND));
        if (actor.role() == MemberRole.CORP && (actor.orgId() == null || site.orgId() != actor.orgId())) {
            throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        }
        return new Point(site.id(), site.lat(), site.lng());
    }

    /** 사업장이 그 기업 것인지. 없는 번호 · 지운 사업장 · 다른 기업의 사업장이면 false 다(근거 입력이 사업장 소유를 확인할 때 쓴다). */
    public boolean belongsToOrg(long siteId, long orgId) {
        return sites.findById(siteId).filter(site -> site.orgId() == orgId).isPresent();
    }

    public record Point(long id, double lat, double lng) {}
}
