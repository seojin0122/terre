package kr.terre.domain.site.application;

import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.MemberRole;

/**
 * 다른 기능(진단·주변 조회 등)이 사업장을 읽을 때 "누가 어느 사업장을 볼 수 있나" 규칙. 기업 담당자는 자기 기업
 * 사업장만, 직원(컨설턴트·관리자)은 고객 사업장도 본다. 볼 수 없으면 없는 사업장과 똑같이 SITE_NOT_FOUND 다.
 *
 * <p>이 규칙을 쓰는 곳(SiteAccess · SiteNearbyService)이 각자 적으면, 한쪽만 바뀌어 같은 사업장이 화면마다
 * 다르게 열린다. 그래서 한곳에 둔다. 사업장 관리 화면(SiteService)은 기업 담당자 전용이라 규칙이 달라 따로 둔다.
 */
final class SiteVisibility {
    private SiteVisibility() {}

    /** 번호로 사업장을 찾고, 요청한 사람이 볼 수 있는지까지 확인해 돌려준다. */
    static Site find(SiteRepository sites, Actor actor, long siteId) {
        // 1) 번호로 사업장을 찾는다. 없으면 SITE_NOT_FOUND 로 거절한다.
        Site site = sites.findById(siteId).orElseThrow(() -> new CustomException(ErrorCode.SITE_NOT_FOUND));
        // 2) 기업 담당자만 자기 기업 사업장으로 제한한다. 직원은 기업 번호가 없어도 고객 사업장을 본다.
        //    예: 사업장 기업 9, 요청자 기업 3이면 없는 것처럼 SITE_NOT_FOUND 를 던진다.
        if (actor.role() == MemberRole.CORP && (actor.orgId() == null || site.orgId() != actor.orgId())) {
            throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        }
        return site;
    }
}
