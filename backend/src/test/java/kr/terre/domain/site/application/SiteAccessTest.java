package kr.terre.domain.site.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.Optional;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.site.model.EnergyMode;
import kr.terre.domain.site.model.IndustryCatalog;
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
        var access=new SiteAccess(sites,mock(IndustryCatalog.class));
        for(Long org:java.util.Arrays.asList(null,4L)) assertThatThrownBy(()->access.readPoint(new Actor(1,MemberRole.CORP,org),9))
                .isInstanceOfSatisfying(CustomException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND));
        for(MemberRole role:ListHolder.STAFF) assertThat(access.readPoint(new Actor(1,role,null),9).id()).isEqualTo(9);
        assertThat(access.readPoint(new Actor(1,MemberRole.CORP,3L),9).lat()).isEqualTo(37);
        assertThatThrownBy(()->access.readPoint(new Actor(1,MemberRole.ADMIN,null),10)).isInstanceOf(CustomException.class);
    }

    @Test void 업종_처리방식이_auto면_업종_자동_발전원을_쓴다() {
        // 준비(Given): 9번 사업장은 업종 "35111"(처리방식 auto)이고, 사업장 자체 발전원 값은 정상적으로 null 이다.
        var sites=mock(SiteRepository.class);var site=mock(Site.class);var industries=mock(IndustryCatalog.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);when(site.industryCode()).thenReturn("35111");when(site.energySource()).thenReturn(null);
        when(sites.findById(9)).thenReturn(Optional.of(site));
        when(industries.energyModeOf("35111")).thenReturn(EnergyMode.AUTO);
        when(industries.energySourceOf("35111")).thenReturn(Optional.of("E_AUTO"));
        var access=new SiteAccess(sites,industries);

        // 실행(When): 진단용 업종 프로필을 읽는다.
        var profile=access.industryProfile(new Actor(1,MemberRole.CORP,3L),9);

        // 검증(Then): auto 이므로 사업장 값(null) 대신 업종의 자동 발전원(E_AUTO)이 나와야 한다.
        assertThat(profile.energySource()).isEqualTo("E_AUTO");
    }

    @Test void 업종_처리방식이_select면_사업장이_고른_발전원을_쓴다() {
        // 준비(Given): 9번 사업장은 업종 "35112"(처리방식 select)이고, 사업장이 "COAL"을 골랐다.
        var sites=mock(SiteRepository.class);var site=mock(Site.class);var industries=mock(IndustryCatalog.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);when(site.industryCode()).thenReturn("35112");when(site.energySource()).thenReturn("COAL");
        when(sites.findById(9)).thenReturn(Optional.of(site));
        when(industries.energyModeOf("35112")).thenReturn(EnergyMode.SELECT);
        var access=new SiteAccess(sites,industries);

        // 실행(When): 진단용 업종 프로필을 읽는다.
        var profile=access.industryProfile(new Actor(1,MemberRole.CORP,3L),9);

        // 검증(Then): select 이므로 사업장이 고른 값(COAL)이 그대로 나와야 한다.
        assertThat(profile.energySource()).isEqualTo("COAL");
    }

    @Test void 업종_처리방식이_none이면_사업장에_남은_예전_발전원_값이_있어도_무시한다() {
        // 준비(Given): 9번 사업장은 업종 "35113"(처리방식 none)인데, 예전에 저장된 발전원 값("E_LEGACY")이 남아 있다.
        var sites=mock(SiteRepository.class);var site=mock(Site.class);var industries=mock(IndustryCatalog.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);when(site.industryCode()).thenReturn("35113");when(site.energySource()).thenReturn("E_LEGACY");
        when(sites.findById(9)).thenReturn(Optional.of(site));
        when(industries.energyModeOf("35113")).thenReturn(EnergyMode.NONE);
        var access=new SiteAccess(sites,industries);

        // 실행(When): 진단용 업종 프로필을 읽는다.
        var profile=access.industryProfile(new Actor(1,MemberRole.CORP,3L),9);

        // 검증(Then): none 이면 발전원을 쓰지 않으므로 예전 값과 무관하게 null 이어야 한다.
        assertThat(profile.energySource()).isNull();
    }

    private static class ListHolder { static final MemberRole[] STAFF={MemberRole.CONSULTANT,MemberRole.ADMIN}; }
}
