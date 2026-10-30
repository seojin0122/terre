package kr.terre.domain.site.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.Optional;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;

class SiteAccessTest {
    @Test void 다른기업은404_직원은기업없이_읽을수있다() {
        var sites=mock(SiteRepository.class);var site=mock(Site.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);when(site.lat()).thenReturn(37d);when(site.lng()).thenReturn(127d);
        when(sites.findById(9)).thenReturn(Optional.of(site));
        var access=new SiteAccess(sites);
        for(Long org:java.util.Arrays.asList(null,4L)) assertThatThrownBy(()->access.readPoint(new Actor(1,MemberRole.CORP,org),9))
                .isInstanceOfSatisfying(CustomException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND));
        for(MemberRole role:ListHolder.STAFF) assertThat(access.readPoint(new Actor(1,role,null),9).id()).isEqualTo(9);
        assertThat(access.readPoint(new Actor(1,MemberRole.CORP,3L),9).lat()).isEqualTo(37);
        assertThatThrownBy(()->access.readPoint(new Actor(1,MemberRole.ADMIN,null),10)).isInstanceOf(CustomException.class);
    }
    private static class ListHolder { static final MemberRole[] STAFF={MemberRole.CONSULTANT,MemberRole.ADMIN}; }
}
