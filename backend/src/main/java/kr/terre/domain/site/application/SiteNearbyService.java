package kr.terre.domain.site.application;

import kr.terre.global.security.actor.Actor;
import org.springframework.stereotype.Service;

/** 사업장 주변 조회의 application 진입점. 이번 RED에서는 HTTP 계약에 필요한 모양만 둔다. */
@Service
public class SiteNearbyService {

    /** 요청자와 사업장 번호를 받아 주변 조회 결과를 돌려줄 자리다. */
    public SiteNearbyView nearby(Actor actor, long siteId) {
        // 1) 실제 공간 조회 · 설정 · 기업 권한은 아직 구현하지 않아 서비스 테스트에서 완료로 오해하지 않게 한다.
        throw new UnsupportedOperationException("사업장 주변 조회는 아직 구현하지 않았습니다.");
    }
}
