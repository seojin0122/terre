package kr.terre.domain.site.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.region.application.RegionReferenceService;
import kr.terre.domain.site.model.EnergyMode;
import kr.terre.domain.site.model.EnergySourceCatalog;
import kr.terre.domain.site.model.GeometryMetrics;
import kr.terre.domain.site.model.IndustryCatalog;
import kr.terre.domain.site.model.IndustryClassification;
import kr.terre.domain.site.model.IndustryIsic;
import kr.terre.domain.site.model.Position;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteBoundary;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SiteServiceTest {

	// 면적 · 대표점 계산 포트를 가짜로 대체한다.
	@Mock
	SiteGeometryCalculator geometryCalculator;

	// 사업장 저장소 포트를 가짜로 대체한다.
	@Mock
	SiteRepository siteRepository;

	// 업종 표 포트를 가짜로 대체한다.
	@Mock
	IndustryCatalog industries;

	// 발전원 표 포트를 가짜로 대체한다. 따로 정하지 않으면 exists 는 false(표에 없음)를 돌려준다.
	@Mock
	EnergySourceCatalog energySources;

	// 기업 공개 서비스를 가짜로 대체한다. 따로 정하지 않으면 nameOf 는 빈 Optional 을 돌려준다.
	@Mock
	OrganizationService organizations;
	@Mock
	RegionReferenceService regions;

	// 위 가짜들을 넣어 테스트 대상 서비스를 만든다.
	@InjectMocks
	SiteService service;

	@Test
	void 기업_담당자가_영역만_넣어_등록하면_계산한_면적과_대표점으로_자기_기업_사업장을_저장한다() {
		// 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		// 준비(Given): 요청에 담길 직사각형 영역(닫힌 고리: 처음 점과 끝 점이 같다)
		SiteBoundary boundary = new SiteBoundary(List.of(List.of(List.of(
				new Position(126.0, 37.0), new Position(127.0, 37.0), new Position(127.0, 38.0),
				new Position(126.0, 38.0), new Position(126.0, 37.0)))));
		// 준비(Given): 계산기는 이 영역에 대해 면적 12.34ha, 대표점(위도 37.5667, 경도 126.9790)을 돌려준다
		given(geometryCalculator.measure(boundary))
				.willReturn(Optional.of(new GeometryMetrics(new BigDecimal("12.34"), 37.5667, 126.9790)));
		// 준비(Given): 저장소는 번호 100이 붙은 저장 결과를 돌려준다
		Site stored = new Site(100L, 3L, "본사 공장", 37.5667, 126.9790, null, new BigDecimal("12.34"),
				boundary, null, null, null, null, null);
		given(siteRepository.save(any(Site.class))).willReturn(stored);
		// 준비(Given): 요청은 영역만 보내고 위도·경도·면적(areaHa)은 비워(null) 둔다
		SiteCommand command = new SiteCommand("본사 공장", null, null, null, null, boundary,
				null, null, null, null, null);

		// 실행(When): 7번 회원이 사업장을 등록한다
		SiteView view = service.register(actor, command);

		// 검증(Then): 저장소에 실제로 넘어간 사업장을 붙잡는다
		ArgumentCaptor<Site> saved = ArgumentCaptor.forClass(Site.class);
		// 검증(Then): save 가 한 번 호출됐고 그때의 인자를 captor 에 담는다
		verify(siteRepository).save(saved.capture());
		// 검증(Then): 사업장의 기업은 요청이 아니라 회원의 소속 기업(3)이어야 한다
		assertThat(saved.getValue().orgId()).isEqualTo(3L);
		// 검증(Then): 이름은 요청 그대로여야 한다
		assertThat(saved.getValue().name()).isEqualTo("본사 공장");
		// 검증(Then): 면적을 비웠으므로 계산한 면적 12.34 를 써야 한다
		assertThat(saved.getValue().areaHa()).isEqualByComparingTo("12.34");
		// 검증(Then): 영역이 있으므로 비어 있던 위도 대신 계산한 대표점 위도여야 한다
		assertThat(saved.getValue().lat()).isEqualTo(37.5667);
		// 검증(Then): 경도도 계산한 대표점 경도여야 한다
		assertThat(saved.getValue().lng()).isEqualTo(126.9790);
		// 검증(Then): 영역은 요청의 영역 그대로 저장돼야 한다
		assertThat(saved.getValue().boundary()).isEqualTo(boundary);
		// 검증(Then): 호출한 쪽에는 저장소가 돌려준 저장 결과(번호 100)가 담겨야 한다
		assertThat(view.site()).isSameAs(stored);
	}

	@Test
	void 기업_담당자가_사업장을_등록하면_결과에_자기_기업의_이름이_담긴다() {
		// 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		// 준비(Given): 요청에 담길 직사각형 영역(닫힌 고리: 처음 점과 끝 점이 같다)
		SiteBoundary boundary = new SiteBoundary(List.of(List.of(List.of(
				new Position(126.0, 37.0), new Position(127.0, 37.0), new Position(127.0, 38.0),
				new Position(126.0, 38.0), new Position(126.0, 37.0)))));
		// 준비(Given): 계산기는 이 영역에 대해 면적 12.34ha, 대표점(위도 37.5667, 경도 126.9790)을 돌려준다
		given(geometryCalculator.measure(boundary))
				.willReturn(Optional.of(new GeometryMetrics(new BigDecimal("12.34"), 37.5667, 126.9790)));
		// 준비(Given): 저장소는 번호 100, 기업 3 인 저장 결과를 돌려준다
		Site stored = new Site(100L, 3L, "본사 공장", 37.5667, 126.9790, null, new BigDecimal("12.34"),
				boundary, null, null, null, null, null);
		given(siteRepository.save(any(Site.class))).willReturn(stored);
		// 준비(Given): 기업 이름 포트는 기업 3 의 이름으로 "테르전자" 를 돌려준다
		given(organizations.nameOf(3L)).willReturn(Optional.of("테르전자"));
		// 준비(Given): 요청은 위도·경도를 0.0 으로 보내고 면적(areaHa)은 비워 둔다
		SiteCommand command = new SiteCommand("본사 공장", 0.0, 0.0, null, null, boundary,
				null, null, null, null, null);

		// 실행(When): 7번 회원이 사업장을 등록한다
		SiteView view = service.register(actor, command);

		// 검증(Then): 화면은 응답의 기업 이름(orgName)을 보여 주므로, 회원의 기업 3 의 이름 "테르전자" 가 담겨야 한다
		assertThat(view.orgName()).isEqualTo("테르전자");
	}

	@Test
	void 도형으로_성립하지_않는_영역이면_INVALID_REQUEST_로_거절하고_저장하지_않는다() {
		// 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		// 준비(Given): 선이 가운데서 엇갈리는 나비 모양 영역 (고리는 닫혀 있고 점도 5개라 모양 검사는 통과한다)
		SiteBoundary bowtie = new SiteBoundary(List.of(List.of(List.of(
				new Position(126.978, 37.566), new Position(126.980, 37.568), new Position(126.978, 37.568),
				new Position(126.980, 37.566), new Position(126.978, 37.566)))));
		// 준비(Given): 계산기는 도형으로 성립하지 않는 영역이라 계산 결과 없이 빈 Optional 을 돌려준다
		given(geometryCalculator.measure(bowtie)).willReturn(Optional.empty());
		// 준비(Given): 영역만 보낸 요청
		SiteCommand command = new SiteCommand("본사 공장", null, null, null, null, bowtie,
				null, null, null, null, null);

		// 실행(When): 7번 회원이 사업장을 등록한다
		// 검증(Then): 사용자가 그린 영역이 잘못됐으므로 INVALID_REQUEST(400) 예외가 나야 한다
		assertThatThrownBy(() -> service.register(actor, command))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST);

		// 검증(Then): 거절했으므로 저장소의 save 는 한 번도 불리면 안 된다
		verify(siteRepository, never()).save(any(Site.class));
	}

	@Test
	void 업종_코드가_업종_표에_없으면_INVALID_REQUEST_로_거절하고_저장하지_않는다() {
		// 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		// 준비(Given): 업종 표에는 "ZZ999" 가 없다. 없으면 빈 Optional 이 돌아온다
		given(industries.nameOf("ZZ999")).willReturn(Optional.empty());
		// 준비(Given): 요청은 표에 없는 업종 코드 "ZZ999" 를 담는다 (영역은 없음)
		SiteCommand command = new SiteCommand("본사 공장", 37.5, 127.0, "ZZ999", null, null,
				null, null, null, null, null);

		// 실행(When): 7번 회원이 사업장을 등록한다
		// 검증(Then): 요청 값이 잘못됐으므로 INVALID_REQUEST(400) 예외가 나야 한다
		assertThatThrownBy(() -> service.register(actor, command))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST);

		// 검증(Then): 거절했으므로 저장소의 save 는 한 번도 불리면 안 된다
		verify(siteRepository, never()).save(any(Site.class));
	}

	@Test
	void 발전원_코드가_발전원_표에_없으면_INVALID_REQUEST_로_거절하고_저장하지_않는다() {
		// 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		// 준비(Given): 발전원 표에는 "ZZZ" 가 없다. 없으면 exists 가 false 를 돌려준다
		given(energySources.exists("ZZZ")).willReturn(false);
		given(industries.nameOf("SELECT")).willReturn(Optional.of("선택형 업종"));
		given(industries.energyModeOf("SELECT")).willReturn(EnergyMode.SELECT);
		// 준비(Given): 선택형 업종에 표에 없는 발전원 코드 "ZZZ" 를 보낸다
		SiteCommand command = new SiteCommand("본사 공장", 37.5, 127.0, "SELECT", null, null,
				"ZZZ", null, null, null, null);

		// 실행(When): 7번 회원이 사업장을 등록한다
		// 검증(Then): 요청 값이 잘못됐으므로 INVALID_REQUEST(400) 예외가 나야 한다 (지금은 DB 외래키 위반까지 가서 503 이 된다)
		assertThatThrownBy(() -> service.register(actor, command))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST);

		// 검증(Then): 거절했으므로 저장소의 save 는 한 번도 불리면 안 된다
		verify(siteRepository, never()).save(any(Site.class));
	}

	@ParameterizedTest
	@EnumSource(EnergyMode.class)
	void 등록과_수정은_업종의_처리_방식에_맞는_발전원만_저장한다(EnergyMode mode) {
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		given(industries.nameOf("IND")).willReturn(Optional.of("시험 업종"));
		given(industries.energyModeOf("IND")).willReturn(mode);
		if (mode == EnergyMode.SELECT) {
			given(energySources.exists("SOLAR")).willReturn(true);
		}
		Site existing = new Site(50L, 3L, "기존 공장", 37.5, 127.0, "IND", null,
				null, "SOLAR", null, null, null, null);
		given(siteRepository.findById(50L)).willReturn(Optional.of(existing));
		given(siteRepository.save(any(Site.class))).willAnswer(invocation -> invocation.getArgument(0));
		SiteCommand command = new SiteCommand("본사 공장", 37.5, 127.0, "IND", null, null,
				"SOLAR", null, null, null, null);

		SiteView registeredView = service.register(actor, command);
		SiteView updatedView = service.update(actor, 50L, command);
		Site registered = registeredView.site();
		Site updated = updatedView.site();

		String expected = mode == EnergyMode.SELECT ? "SOLAR" : null;
		assertThat(registered.energySource()).isEqualTo(expected);
		assertThat(updated.energySource()).isEqualTo(expected);
		assertThat(registeredView.energyMode()).isEqualTo(mode);
		assertThat(updatedView.energyMode()).isEqualTo(mode);
		if (mode != EnergyMode.SELECT) {
			verify(energySources, never()).exists(anyString());
		}
	}

	@Test
	void 선택형_수정에서_없는_발전원은_저장_전에_거절한다() {
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		given(industries.nameOf("SELECT")).willReturn(Optional.of("선택형 업종"));
		given(industries.energyModeOf("SELECT")).willReturn(EnergyMode.SELECT);
		Site existing = new Site(50L, 3L, "기존 공장", 37.5, 127.0, "SELECT", null,
				null, "SOLAR", null, null, null, null);
		given(siteRepository.findById(50L)).willReturn(Optional.of(existing));
		SiteCommand command = new SiteCommand("본사 공장", 37.5, 127.0, "SELECT", null, null,
				"ZZZ", null, null, null, null);

		assertThatThrownBy(() -> service.update(actor, 50L, command))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST);
		verify(siteRepository, never()).save(any(Site.class));
	}

	@Test
	void 업종을_선택하지_않으면_등록과_수정에서_발전원을_비운다() {
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		Site existing = new Site(50L, 3L, "기존 공장", 37.5, 127.0, "SELECT", null,
				null, "SOLAR", null, null, null, null);
		given(siteRepository.findById(50L)).willReturn(Optional.of(existing));
		given(siteRepository.save(any(Site.class))).willAnswer(invocation -> invocation.getArgument(0));
		SiteCommand command = new SiteCommand("본사 공장", 37.5, 127.0, null, null, null,
				"ZZZ", null, null, null, null);

		assertThat(service.register(actor, command).site().energySource()).isNull();
		assertThat(service.update(actor, 50L, command).site().energySource()).isNull();
		verify(energySources, never()).exists(anyString());
	}

	@Test
	void 다른_기업의_사업장을_수정하면_SITE_NOT_FOUND_로_거절하고_저장하지_않는다() {
		// 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		// 준비(Given): 50번 사업장은 기업 9 소유다 (회원의 기업 3 과 다르다)
		Site otherOrgSite = new Site(50L, 9L, "남의 공장", 37.5, 127.0, null, null,
				null, null, null, null, null, null);
		given(siteRepository.findById(50L)).willReturn(Optional.of(otherOrgSite));
		// 준비(Given): 수정 요청 내용 (영역은 없음)
		SiteCommand command = new SiteCommand("바꾼 이름", 37.5, 127.0, null, null, null,
				null, null, null, null, null);

		// 실행(When): 7번 회원이 50번 사업장을 수정한다
		// 검증(Then): 다른 기업 것은 존재하지 않는 것처럼 SITE_NOT_FOUND(404) 예외가 나야 한다
		assertThatThrownBy(() -> service.update(actor, 50L, command))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.SITE_NOT_FOUND);

		// 검증(Then): 거절했으므로 저장소의 save 는 한 번도 불리면 안 된다
		verify(siteRepository, never()).save(any(Site.class));
	}

	@Test
	void 다른_기업의_사업장을_삭제하면_SITE_NOT_FOUND_로_거절하고_삭제하지_않는다() {
		// 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		// 준비(Given): 50번 사업장은 기업 9 소유다 (회원의 기업 3 과 다르다)
		Site otherOrgSite = new Site(50L, 9L, "남의 공장", 37.5, 127.0, null, null,
				null, null, null, null, null, null);
		given(siteRepository.findById(50L)).willReturn(Optional.of(otherOrgSite));

		// 실행(When): 7번 회원이 50번 사업장을 삭제한다
		// 검증(Then): 다른 기업 것은 존재하지 않는 것처럼 SITE_NOT_FOUND(404) 예외가 나야 한다
		assertThatThrownBy(() -> service.delete(actor, 50L))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.SITE_NOT_FOUND);

		// 검증(Then): 거절했으므로 저장소의 deleteById 는 한 번도 불리면 안 된다
		verify(siteRepository, never()).deleteById(anyLong());
	}

	@Test
	void 기업_담당자가_목록을_조회하면_자기_기업_사업장만_기업_이름과_업종_이름을_담아_돌려준다() {
		// 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		// 준비(Given): 기업 3 소유 사업장 하나. 업종 코드 "24111" 이 있다
		Site withIndustry = new Site(100L, 3L, "본사 공장", 37.5, 127.0, "24111", null,
				null, null, null, null, null, null);
		// 준비(Given): 기업 3 소유 사업장 또 하나. 업종 코드가 없다(null)
		Site withoutIndustry = new Site(101L, 3L, "물류 창고", 37.6, 127.1, null, null,
				null, null, null, null, null, null);
		// 준비(Given): 저장소는 기업 3 으로 찾으면 위 두 사업장을 돌려준다 (다른 기업 사업장은 애초에 오지 않는다)
		given(siteRepository.findAllByOrgId(3L)).willReturn(List.of(withIndustry, withoutIndustry));
		// 준비(Given): 기업 이름 포트는 기업 3 의 이름으로 "테르전자" 를 돌려준다
		given(organizations.nameOf(3L)).willReturn(Optional.of("테르전자"));
		// 준비(Given): 업종 표는 코드 "24111" 의 이름으로 "1차 철강 제조업" 을 돌려준다
		given(industries.nameOf("24111")).willReturn(Optional.of("1차 철강 제조업"));
		given(industries.energyModeOf("24111")).willReturn(EnergyMode.SELECT);

		// 실행(When): 7번 회원이 사업장 목록을 조회한다
		List<SiteView> views = service.list(actor);

		// 검증(Then): 저장소가 돌려준 사업장이 두 개이므로 결과도 두 개여야 한다
		assertThat(views).hasSize(2);
		// 검증(Then): 첫 번째(업종 코드 있음)는 저장소가 돌려준 사업장 그대로 담겨야 한다
		assertThat(views.get(0).site()).isSameAs(withIndustry);
		// 검증(Then): 두 번째(업종 코드 없음)도 저장소가 돌려준 사업장 그대로 담겨야 한다
		assertThat(views.get(1).site()).isSameAs(withoutIndustry);
		// 검증(Then): 화면이 기업 이름을 보여 주므로 모든 결과에 회원의 기업 이름 "테르전자" 가 담겨야 한다
		assertThat(views).extracting(SiteView::orgName).containsOnly("테르전자");
		// 검증(Then): 업종 코드 "24111" 이 있는 사업장은 업종 표에서 찾은 이름이 담겨야 한다
		assertThat(views.get(0).industryName()).isEqualTo("1차 철강 제조업");
		assertThat(views.get(0).energyMode()).isEqualTo(EnergyMode.SELECT);
		// 검증(Then): 업종 코드가 없는(null) 사업장은 업종 이름도 null 이어야 한다 (빈 문자열이나 0 이 아니다)
		assertThat(views.get(1).industryName()).isNull();
		assertThat(views.get(1).energyMode()).isNull();
	}

	@Test
	void 기업_담당자가_자기_기업_사업장의_상세를_조회하면_사업장과_기업_이름과_업종_이름을_담아_돌려준다() {
		// 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		// 준비(Given): 50번 사업장은 기업 3 소유이고 업종 코드 "24111" 이 있다
		Site ownSite = new Site(50L, 3L, "본사 공장", 37.5, 127.0, "24111", null,
				null, null, null, null, null, null);
		// 준비(Given): 저장소는 50번으로 찾으면 위 사업장을 돌려준다
		given(siteRepository.findById(50L)).willReturn(Optional.of(ownSite));
		// 준비(Given): 기업 이름 포트는 기업 3 의 이름으로 "테르전자" 를 돌려준다
		given(organizations.nameOf(3L)).willReturn(Optional.of("테르전자"));
		// 준비(Given): 업종 표는 코드 "24111" 의 이름으로 "1차 철강 제조업" 을 돌려준다
		given(industries.nameOf("24111")).willReturn(Optional.of("1차 철강 제조업"));
		given(industries.energyModeOf("24111")).willReturn(EnergyMode.SELECT);

		// 실행(When): 7번 회원이 50번 사업장의 상세를 조회한다
		SiteView view = service.get(actor, 50L);

		// 검증(Then): 결과의 사업장은 저장소가 돌려준 사업장 그대로여야 한다
		assertThat(view.site()).isSameAs(ownSite);
		// 검증(Then): 화면이 기업 이름을 보여 주므로 회원의 기업 3 의 이름 "테르전자" 가 담겨야 한다
		assertThat(view.orgName()).isEqualTo("테르전자");
		// 검증(Then): 업종 코드 "24111" 에 해당하는 업종 이름이 담겨야 한다
		assertThat(view.industryName()).isEqualTo("1차 철강 제조업");
		assertThat(view.energyMode()).isEqualTo(EnergyMode.SELECT);
	}

	@Test
	void 사업장_상세를_조회하면_업종에_연결된_국제_업종도_담아_돌려준다() {
		// 준비(Given): 기업 3 소속 기업 담당자와, 업종 코드 "35112" 가 있는 기업 3 의 50번 사업장
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		Site ownSite = new Site(50L, 3L, "발전소", 37.5, 127.0, "35112", null,
				null, null, null, null, null, null);
		given(siteRepository.findById(50L)).willReturn(Optional.of(ownSite));
		given(industries.nameOf("35112")).willReturn(Optional.of("기타 발전업"));
		given(industries.energyModeOf("35112")).willReturn(EnergyMode.SELECT);
		// 준비(Given): 업종 표는 이 업종에 국제 업종 두 개(3510, 3520)가 연결돼 있다고 답한다
		List<IndustryIsic> isics = List.of(new IndustryIsic("3510", "전기 발전 · 송전 · 배전"),
				new IndustryIsic("3520", "가스 제조 · 배관 공급"));
		given(industries.classificationOf("35112")).willReturn(Optional.of(new IndustryClassification(isics, null)));

		// 실행(When): 상세를 조회한다
		SiteView view = service.get(actor, 50L);

		// 검증(Then): 저장하지 않는 참고 정보라 조회할 때마다 업종 표에서 읽어 담는다
		assertThat(view.isics()).isEqualTo(isics);
	}
}
