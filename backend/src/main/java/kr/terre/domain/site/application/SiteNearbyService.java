package kr.terre.domain.site.application;

import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireOrg;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 사업장 주변 조회의 application 진입점. 현재는 사업장 소유권을 확인하고 후속 조회는 미구현 상태다. */
@Service
@RequiredArgsConstructor
public class SiteNearbyService {

    // 사업장 존재와 기업 소유 여부를 확인할 저장소 포트다.
    private final SiteRepository siteRepository;

    /** 기업 담당자와 소속 기업을 먼저 확인하고, 없는 사업장과 타 기업 사업장을 같은 404로 거절한다. */
    @RequireRole(MemberRole.CORP)
    @RequireOrg
    public SiteNearbyView nearby(Actor actor, long siteId) {
        // 1) 번호로 사업장을 찾는다. 없으면 빈 Optional이 오며 SITE_NOT_FOUND로 거절한다.
        Site site = siteRepository.findById(siteId)
                .orElseThrow(() -> new CustomException(ErrorCode.SITE_NOT_FOUND));
        // 2) 기업 번호가 없거나 다르면 같은 오류로 거절한다. null은 먼저 걸러 숫자로 풀 때의 500 오류를 막는다.
        if (actor.orgId() == null || site.orgId() != actor.orgId()) {
            // 2-1) 예: 사업장 기업 9, 요청자 기업 3이면 SITE_NOT_FOUND를 던진다.
            throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        }
        // 3) 내 기업 사업장의 후속 공간 조회·집계는 아직 구현하지 않아 명시적으로 중단한다.
        throw new UnsupportedOperationException("사업장 주변 조회는 아직 구현하지 않았습니다.");
    }
}
