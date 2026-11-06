package kr.terre.domain.site.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.model.AreaHit;
import kr.terre.domain.site.model.AreaLayerSummary;
import kr.terre.domain.site.model.EnergyMode;
import kr.terre.domain.site.model.IndustryCatalog;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteNearbySpatialRepository;
import kr.terre.domain.site.model.SiteProtectedAreaCandidate;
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
        var access=new SiteAccess(sites,mock(IndustryCatalog.class),mock(SiteNearbySpatialRepository.class));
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
        when(sites.inputRevisionOf(9)).thenReturn(Optional.of(5L));
        when(industries.energyModeOf("35111")).thenReturn(EnergyMode.AUTO);
        when(industries.energySourceOf("35111")).thenReturn(Optional.of("E_AUTO"));
        var access=new SiteAccess(sites,industries,mock(SiteNearbySpatialRepository.class));

        // 실행(When): 진단용 업종 프로필을 읽는다.
        var profile=access.industryProfile(new Actor(1,MemberRole.CORP,3L),9);

        // 검증(Then): auto 이므로 사업장 값(null) 대신 업종의 자동 발전원(E_AUTO)이 나와야 하고,
        // 사업장의 지금 입력 변경 번호(5)도 같이 나와야 한다(진단 저장 때 스냅샷으로 남길 값).
        assertThat(profile.energySource()).isEqualTo("E_AUTO");
        assertThat(profile.inputRevision()).isEqualTo(5L);
    }

    @Test void 업종_처리방식이_select면_사업장이_고른_발전원을_쓴다() {
        // 준비(Given): 9번 사업장은 업종 "35112"(처리방식 select)이고, 사업장이 "COAL"을 골랐다.
        var sites=mock(SiteRepository.class);var site=mock(Site.class);var industries=mock(IndustryCatalog.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);when(site.industryCode()).thenReturn("35112");when(site.energySource()).thenReturn("COAL");
        when(sites.findById(9)).thenReturn(Optional.of(site));
        when(industries.energyModeOf("35112")).thenReturn(EnergyMode.SELECT);
        var access=new SiteAccess(sites,industries,mock(SiteNearbySpatialRepository.class));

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
        var access=new SiteAccess(sites,industries,mock(SiteNearbySpatialRepository.class));

        // 실행(When): 진단용 업종 프로필을 읽는다.
        var profile=access.industryProfile(new Actor(1,MemberRole.CORP,3L),9);

        // 검증(Then): none 이면 발전원을 쓰지 않으므로 예전 값과 무관하게 null 이어야 한다.
        assertThat(profile.energySource()).isNull();
    }

    @Test void 보호지역_안이면_거리를_0으로_본다() {
        // 준비(Given): 사업장 대표점이 "연관있음" 보호지역(sensitiveArea=true) 안에 있다(pointInside=true).
        var sites=mock(SiteRepository.class);var site=mock(Site.class);var nearby=mock(SiteNearbySpatialRepository.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);
        when(sites.findById(9)).thenReturn(Optional.of(site));
        var candidate=new SiteProtectedAreaCandidate(1L,"NATURE_RESERVE",0d,true,false);
        var hit=new AreaHit(candidate,"자연환경보전지역","보전지역A",true,"출처",Map.of());
        when(nearby.protectedAreas(site,List.of(500))).thenReturn(List.of(hit));
        when(nearby.areaLayerSummary(site,List.of(500))).thenReturn(new AreaLayerSummary(true,true,Map.of()));
        var access=new SiteAccess(sites,mock(IndustryCatalog.class),nearby);

        // 실행(When): 위치 민감도 판정에 쓸 사실을 읽는다.
        var facts=access.locationFacts(new Actor(1,MemberRole.CORP,3L),9,500);

        // 검증(Then): 내부(inside)이므로 거리는 0, 보호지역 자료 유무는 true 다.
        assertThat(facts.nearestSensitiveAreaM()).isEqualTo(0d);
        assertThat(facts.protectedLayerAvailable()).isTrue();
        assertThat(facts.insideSensitive()).isTrue();
        assertThat(facts.protectedWithinCore()).isEqualTo(1);
        assertThat(facts.nearest()).extracting(SiteAccess.NearbySensitiveArea::name).containsExactly("보전지역A");
    }

    @Test void 연관없음_보호지역은_빼고_연관있는_것_중_가장_가까운_거리를_남긴다() {
        // 준비(Given): 후보 두 개. P1 은 연관없음(sensitiveArea=false, 거리 10m, 더 가까움), P2 는 연관있음(거리 200m).
        var sites=mock(SiteRepository.class);var site=mock(Site.class);var nearby=mock(SiteNearbySpatialRepository.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);
        when(sites.findById(9)).thenReturn(Optional.of(site));
        var p1=new AreaHit(new SiteProtectedAreaCandidate(1L,"BUFFER",10d,false,false),"참고용","P1",false,"출처",Map.of());
        var p2=new AreaHit(new SiteProtectedAreaCandidate(2L,"NATURE_RESERVE",200d,false,false),"자연환경보전지역","P2",true,"출처",Map.of());
        when(nearby.protectedAreas(site,List.of(500))).thenReturn(List.of(p1,p2));
        when(nearby.areaLayerSummary(site,List.of(500))).thenReturn(new AreaLayerSummary(true,true,Map.of()));
        var access=new SiteAccess(sites,mock(IndustryCatalog.class),nearby);

        // 실행(When): 위치 민감도 판정에 쓸 사실을 읽는다.
        var facts=access.locationFacts(new Actor(1,MemberRole.CORP,3L),9,500);

        // 검증(Then): 연관없음(P1, 10m)은 제외되고 연관있는 P2(200m)가 남아야 한다 — 더 가깝다고 P1을 쓰면 안 된다.
        assertThat(facts.nearestSensitiveAreaM()).isEqualTo(200d);
        assertThat(facts.insideSensitive()).isFalse();
        assertThat(facts.protectedWithinCore()).isEqualTo(1);
        assertThat(facts.nearest()).extracting(SiteAccess.NearbySensitiveArea::name).containsExactly("P2");
    }

    @Test void 근처에_연관있는_보호지역이_없으면_거리는_null이다() {
        // 준비(Given): 후보가 전혀 없다.
        var sites=mock(SiteRepository.class);var site=mock(Site.class);var nearby=mock(SiteNearbySpatialRepository.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);
        when(sites.findById(9)).thenReturn(Optional.of(site));
        when(nearby.protectedAreas(site,List.of(500))).thenReturn(List.of());
        when(nearby.areaLayerSummary(site,List.of(500))).thenReturn(new AreaLayerSummary(true,false,Map.of()));
        var access=new SiteAccess(sites,mock(IndustryCatalog.class),nearby);

        // 실행(When): 위치 민감도 판정에 쓸 사실을 읽는다.
        var facts=access.locationFacts(new Actor(1,MemberRole.CORP,3L),9,500);

        // 검증(Then): 거리는 null, 보호지역 "연관있음" 자료 유무(sensitiveLayer)는 false 다.
        assertThat(facts.nearestSensitiveAreaM()).isNull();
        assertThat(facts.protectedLayerAvailable()).isFalse();
    }

    @Test void 진단요약_갱신은_소유권_확인_후_저장소에_그대로_넘긴다() {
        // 준비(Given): 9번 사업장은 기업 3 소속이다.
        var sites=mock(SiteRepository.class);var site=mock(Site.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);
        when(sites.findById(9)).thenReturn(Optional.of(site));
        var access=new SiteAccess(sites,mock(IndustryCatalog.class),mock(SiteNearbySpatialRepository.class));

        // 실행(When): 자기 기업(3) 담당자가 진단 요약을 갱신한다.
        access.recordDiagnosisSummary(new Actor(1,MemberRole.CORP,3L),9,"HIGH",2,1,0);

        // 검증(Then): 저장소에 받은 값 그대로 넘겨야 한다.
        verify(sites).updateDiagnosisSummary(9,"HIGH",2,1,0);

        // 검증(Then): 다른 기업(4) 담당자면 404 로 막혀야 하고, 이때 저장소에는 갱신 요청이 가면 안 된다.
        assertThatThrownBy(()->access.recordDiagnosisSummary(new Actor(1,MemberRole.CORP,4L),9,"MID",1,0,0))
                .isInstanceOf(CustomException.class);
        verify(sites, never()).updateDiagnosisSummary(9,"MID",1,0,0);
    }

    @Test void 업종코드만_읽을때는_발전원_처리방식을_조회하지_않아_업종미선택도_예외없이_돌려준다() {
        // 준비(Given): 9번 사업장은 업종을 선택하지 않았다(industryCode=null).
        var sites=mock(SiteRepository.class);var site=mock(Site.class);var industries=mock(IndustryCatalog.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);when(site.industryCode()).thenReturn(null);
        when(sites.findById(9)).thenReturn(Optional.of(site));
        var access=new SiteAccess(sites,industries,mock(SiteNearbySpatialRepository.class));

        // 실행(When)+검증(Then): industryCodeOf 는 null 을 그대로 돌려주고, energyModeOf 를 전혀 부르지 않아야 한다
        // (업종 유효성을 미리 검사해야 하는 호출이 industryProfile 보다 먼저 안전하게 쓸 수 있는 이유다).
        assertThat(access.industryCodeOf(new Actor(1,MemberRole.CORP,3L),9)).isNull();
        verify(industries, never()).energyModeOf(any());

        // 검증(Then): 다른 기업 사업장이면 404.
        assertThatThrownBy(()->access.industryCodeOf(new Actor(1,MemberRole.CORP,4L),9))
                .isInstanceOf(CustomException.class);
    }

    @Test void 입력변경번호만_읽을때도_발전원_처리방식을_조회하지_않는다() {
        // 준비(Given): 9번 사업장의 지금 입력 변경 번호는 7이다.
        var sites=mock(SiteRepository.class);var site=mock(Site.class);var industries=mock(IndustryCatalog.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);
        when(sites.findById(9)).thenReturn(Optional.of(site));
        when(sites.inputRevisionOf(9)).thenReturn(Optional.of(7L));
        var access=new SiteAccess(sites,industries,mock(SiteNearbySpatialRepository.class));

        // 실행(When)+검증(Then): 저장소 값(7)을 그대로 돌려줘야 하고, energyModeOf 는 부르지 않아야 한다
        // (업종이 지워진 뒤에도 과거 진단 조회가 깨지지 않게 하는 이유다).
        assertThat(access.inputRevisionOf(new Actor(1,MemberRole.CORP,3L),9)).isEqualTo(7L);
        verify(industries, never()).energyModeOf(any());
    }

    @Test void 입력변경번호가_없으면_0을_돌려준다() {
        // 준비(Given): 저장소에 입력 변경 번호가 아직 없다(한 번도 안 바뀜).
        var sites=mock(SiteRepository.class);var site=mock(Site.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);
        when(sites.findById(9)).thenReturn(Optional.of(site));
        when(sites.inputRevisionOf(9)).thenReturn(Optional.empty());
        var access=new SiteAccess(sites,mock(IndustryCatalog.class),mock(SiteNearbySpatialRepository.class));

        // 실행(When)+검증(Then)
        assertThat(access.inputRevisionOf(new Actor(1,MemberRole.CORP,3L),9)).isEqualTo(0L);
    }

    @Test void 입력스냅샷은_사업장의_면적_공정_규모_원료_활동설명_지역코드를_좁게_돌려준다() {
        // 준비(Given): 9번 사업장이 입력한 사업 활동 정보.
        var sites=mock(SiteRepository.class);var site=mock(Site.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);
        when(site.areaHa()).thenReturn(new java.math.BigDecimal("2.50"));
        when(site.processText()).thenReturn("공정 설명");
        when(site.scaleText()).thenReturn("규모 설명");
        when(site.materialText()).thenReturn("원료 설명");
        when(site.activityNote()).thenReturn("활동 설명");
        when(site.regionCode()).thenReturn("11000");
        when(sites.findById(9)).thenReturn(Optional.of(site));
        var access=new SiteAccess(sites,mock(IndustryCatalog.class),mock(SiteNearbySpatialRepository.class));

        // 실행(When)
        var snapshot=access.inputSnapshot(new Actor(1,MemberRole.CORP,3L),9);

        // 검증(Then): 저장된 값이 그대로 담겨야 한다.
        assertThat(snapshot.areaHa()).isEqualTo(new java.math.BigDecimal("2.50"));
        assertThat(snapshot.processText()).isEqualTo("공정 설명");
        assertThat(snapshot.scaleText()).isEqualTo("규모 설명");
        assertThat(snapshot.materialText()).isEqualTo("원료 설명");
        assertThat(snapshot.activityNote()).isEqualTo("활동 설명");
        assertThat(snapshot.regionCode()).isEqualTo("11000");

        // 검증(Then): 다른 기업 사업장이면 404.
        assertThatThrownBy(()->access.inputSnapshot(new Actor(1,MemberRole.CORP,4L),9))
                .isInstanceOf(CustomException.class);
    }

    @Test void 사업장헤더는_요청자_소속이_아니라_대상_사업장_자신의_소속기업번호를_돌려준다() {
        // 준비(Given): 9번 사업장은 기업 3 소속, 이름 "테스트 사업장".
        var sites=mock(SiteRepository.class);var site=mock(Site.class);
        when(site.id()).thenReturn(9L);when(site.orgId()).thenReturn(3L);when(site.name()).thenReturn("테스트 사업장");
        when(sites.findById(9)).thenReturn(Optional.of(site));
        var access=new SiteAccess(sites,mock(IndustryCatalog.class),mock(SiteNearbySpatialRepository.class));

        // 실행(When): 기업 소속이 없는 직원(CONSULTANT, actor.orgId=null)이 조회한다.
        var header=access.headerOf(new Actor(1,MemberRole.CONSULTANT,null),9);

        // 검증(Then): actor.orgId 가 null 이어도, 대상 사업장 자신의 소속 기업 번호(3)가 나와야 한다.
        assertThat(header.id()).isEqualTo(9L);
        assertThat(header.orgId()).isEqualTo(3L);
        assertThat(header.name()).isEqualTo("테스트 사업장");

        // 검증(Then): 다른 기업 CORP 담당자면 404.
        assertThatThrownBy(()->access.headerOf(new Actor(1,MemberRole.CORP,4L),9))
                .isInstanceOf(CustomException.class);
    }

    @Test void 사업장목록조회는_소유권_확인_없이_그기업_사업장_번호와_이름만_저장소_순서대로_돌려준다() {
        // 준비(Given): 가짜 사업장 저장소를 만든다. SiteRepository.findAllByOrgId 포트를 쓴다.
        var sites=mock(SiteRepository.class);
        // 준비(Given): 기업 3의 사업장 두 곳을 저장소가 돌려줄 순서(10번 먼저, 7번 다음)대로 만든다.
        var siteA=mock(Site.class);var siteB=mock(Site.class);
        when(siteA.id()).thenReturn(10L);when(siteA.name()).thenReturn("A공장");
        when(siteB.id()).thenReturn(7L);when(siteB.name()).thenReturn("B공장");
        // 준비(Given): 저장소가 기업 3으로 물으면 위 순서(10번, 7번) 그대로 돌려주게 한다.
        when(sites.findAllByOrgId(3L)).thenReturn(List.of(siteA,siteB));
        // 준비(Given): sitesOf 는 업종 기준표·공간 저장소를 쓰지 않으므로 생성자만 맞추려고 가짜로 채운다.
        var access=new SiteAccess(sites,mock(IndustryCatalog.class),mock(SiteNearbySpatialRepository.class));

        // 실행(When): Actor 없이 기업 번호(3)만으로 그 기업의 사업장 목록을 읽는다.
        // belongsToOrg 와 같은 성격이다 - 호출자(report 도메인의 조회 서비스)가 이미 Actor 로 orgId 를
        // 정했다고 보고, 여기서는 소유권(다른 기업 사업장인지)을 다시 확인하지 않는다.
        var result=access.sitesOf(3L);

        // 검증(Then): 저장소가 준 순서(10번, 7번) 그대로 SiteRef(번호, 이름) 목록으로 옮겨야 한다.
        assertThat(result).containsExactly(
                new SiteAccess.SiteRef(10L,"A공장"),
                new SiteAccess.SiteRef(7L,"B공장"));
    }

    @Test void 기업번호조회는_그사업장이_속한_기업번호를_돌려주고_다른기업담당자는404다() {
        // 준비(Given): 9번 사업장은 3번 기업 것이다.
        var sites=mock(SiteRepository.class);var site=mock(Site.class);
        when(site.orgId()).thenReturn(3L);
        when(sites.findById(9L)).thenReturn(Optional.of(site));
        var access=new SiteAccess(sites,mock(IndustryCatalog.class),mock(SiteNearbySpatialRepository.class));

        // 실행(When)+검증(Then): 자기 기업(3) 담당자 · 소속 기업 없는 직원 모두 3번 기업 번호를 받는다.
        assertThat(access.orgIdOf(new Actor(1,MemberRole.CORP,3L),9L)).isEqualTo(3L);
        assertThat(access.orgIdOf(new Actor(1,MemberRole.CONSULTANT,null),9L)).isEqualTo(3L);

        // 검증(Then): 다른 기업(4) 담당자는 404 다.
        assertThatThrownBy(()->access.orgIdOf(new Actor(1,MemberRole.CORP,4L),9L))
                .isInstanceOfSatisfying(CustomException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND));
    }

    private static class ListHolder { static final MemberRole[] STAFF={MemberRole.CONSULTANT,MemberRole.ADMIN}; }
}
