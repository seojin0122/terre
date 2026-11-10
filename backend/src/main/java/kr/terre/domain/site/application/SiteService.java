package kr.terre.domain.site.application;

import java.math.BigDecimal;
import java.util.List;
import kr.terre.domain.region.application.RegionReference;
import kr.terre.domain.region.application.RegionReferenceService;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.site.model.EnergyMode;
import kr.terre.domain.site.model.EnergySourceCatalog;
import kr.terre.domain.site.model.GeometryMetrics;
import kr.terre.domain.site.model.IndustryCatalog;
import kr.terre.domain.site.model.IndustryClassification;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireOrg;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 사업장 유스케이스. */
@Service
@RequiredArgsConstructor
public class SiteService {

	// 영역의 면적과 대표점을 계산하는 포트.
	private final SiteGeometryCalculator geometryCalculator;
	// 사업장 저장소 포트.
	private final SiteRepository siteRepository;
	// 업종 코드가 업종 표에 있는지 확인하는 포트.
	private final IndustryCatalog industries;
	// 발전원 코드가 발전원 표에 있는지 확인하는 포트 (등록 · 수정에서 없는 코드를 거절하는 데 쓴다).
	private final EnergySourceCatalog energySources;
	// 기업 도메인의 공개 서비스 (등록 · 수정 결과의 기업 이름을 기업 번호로 찾는 데 쓴다).
	private final OrganizationService organizations;
	private final RegionReferenceService regions;

	/** 사업장을 등록한다. 기업 담당자(CORP)이면서 소속 기업이 있는 회원만 부를 수 있다(권한은 AOP 가 확인한다). */
	@RequireRole(MemberRole.CORP)
	@RequireOrg
	@Transactional
	public SiteView register(Actor actor, SiteCommand command) {
		// 1) 업종 코드를 확인하고 업종 이름을 얻는다 (표에 없으면 잘못된 요청 예외)
		String industryName = industryNameOf(command);
		EnergyMode energyMode = lookupEnergyMode(command.industryCode());
		// 2) 발전원은 buildSite 에서 업종의 처리 방식에 맞춰 정리하고 검증한다
		// 3) 기업은 요청이 아니라 요청한 사람의 소속 기업으로 정해 사업장을 만든다 (아직 저장 전이라 번호는 null)
		Site site = buildSite(null, actor.orgId(), command, energyMode);
		// 4) 저장하면 번호가 붙은 저장 결과가 돌아온다
		Site saved = siteRepository.save(site);
		// 5) 요청한 사람의 기업 이름을 찾는다 (예: 기업 3 이면 "테르전자", 못 찾으면 null — orgNameOf 참고)
		String orgName = orgNameOf(actor);
		// 6) 저장 결과 · 기업 이름 · 업종 이름을 묶어 돌려준다
		return viewOf(saved, orgName, industryName, energyMode);
	}

	/** 내 기업의 사업장 목록을 조회한다. 기업 담당자(CORP)이면서 소속 기업이 있어야 한다(AOP 가 확인). */
	@RequireRole(MemberRole.CORP)
	@RequireOrg
	public List<SiteView> list(Actor actor) {
		// 1) 내 기업의 사업장을 모두 읽는다 (없으면 빈 목록)
		List<Site> sites = siteRepository.findAllByOrgId(actor.orgId());
		// 2) 기업 이름은 모든 사업장이 같으므로 한 번만 찾는다 (예: 기업 3 이면 "테르전자", 못 찾으면 null)
		String orgName = orgNameOf(actor);
		// 3) 사업장마다 업종 이름을 찾아 (사업장, 기업 이름, 업종 이름) 으로 묶는다
		var regionRows = regions.hierarchies(sites.stream().map(Site::regionCode).toList());
		return sites.stream()
				.map(site -> viewOf(site, orgName, lookupIndustryName(site.industryCode()),
						lookupEnergyMode(site.industryCode()), site.regionCode() == null ? null : regionRows.get(site.regionCode())))
				.toList();
	}

	/** 리뉴얼의 고객사 선택용 읽기. 기존 기업 담당자의 관리 API 권한은 바꾸지 않는다. */
	@RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
	public List<SiteView> listForStaff(Actor actor, long orgId) {
		if (actor.role() != MemberRole.CONSULTANT && actor.role() != MemberRole.ADMIN)
			throw new CustomException(ErrorCode.FORBIDDEN);
		String orgName = organizations.nameOf(orgId).orElseThrow(() -> new CustomException(ErrorCode.SITE_NOT_FOUND));
		return siteRepository.findAllByOrgId(orgId).stream()
				.map(site -> viewOf(site, orgName, lookupIndustryName(site.industryCode()), lookupEnergyMode(site.industryCode())))
				.toList();
	}

	@RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
	public SiteView getForStaff(Actor actor, long siteId) {
		if (actor.role() != MemberRole.CONSULTANT && actor.role() != MemberRole.ADMIN)
			throw new CustomException(ErrorCode.FORBIDDEN);
		Site site = SiteVisibility.find(siteRepository, actor, siteId);
		return viewOf(site, organizations.nameOf(site.orgId()).orElse(null),
				lookupIndustryName(site.industryCode()), lookupEnergyMode(site.industryCode()));
	}

	/** 내 기업의 사업장 하나를 상세 조회한다(영역 포함). 없는 번호와 다른 기업의 사업장은 똑같이 SITE_NOT_FOUND 로 거절한다. 기업 담당자이면서 소속 기업이 있어야 한다(AOP 가 확인). */
	@RequireRole(MemberRole.CORP)
	@RequireOrg
	public SiteView get(Actor actor, long siteId) {
		// 1~2) 내 기업의 사업장을 찾는다. 없거나 남의 사업장이면 SITE_NOT_FOUND 예외 (findOwnSite 참고)
		Site site = findOwnSite(actor, siteId);
		// 3) 요청한 사람의 기업 이름을 찾는다 (예: 기업 3 이면 "테르전자", 못 찾으면 null — orgNameOf 참고)
		String orgName = orgNameOf(actor);
		// 4) 업종 이름을 찾는다 (코드가 없거나 표에 없으면 조회라서 막지 않고 null — lookupIndustryName 참고)
		String industryName = lookupIndustryName(site.industryCode());
		// 5) 사업장 · 기업 이름 · 업종 이름을 묶어 돌려준다
		return viewOf(site, orgName, industryName, lookupEnergyMode(site.industryCode()));
	}

	/** 사업장을 수정한다. 없는 번호와 다른 기업의 사업장은 구분하지 않고 똑같이 SITE_NOT_FOUND 로 거절한다. 기업 담당자이면서 소속 기업이 있어야 한다(AOP 가 확인). */
	@RequireRole(MemberRole.CORP)
	@RequireOrg
	@Transactional
	public SiteView update(Actor actor, long siteId, SiteCommand command) {
		// 1~2) 내 기업의 사업장을 찾는다. 없거나 남의 사업장이면 SITE_NOT_FOUND 예외 (findOwnSite 참고)
		Site existing = findOwnSite(actor, siteId);
		// 3) 업종 코드를 확인하고 업종 이름을 얻는다 (표에 없으면 잘못된 요청 예외)
		String industryName = industryNameOf(command);
		EnergyMode energyMode = lookupEnergyMode(command.industryCode());
		// 4) 발전원은 buildSite 에서 업종의 처리 방식에 맞춰 정리하고 검증한다
		// 5) 같은 번호 · 같은 기업으로 새 값을 담은 사업장을 만든다 (대표점 · 면적 계산 규칙은 등록과 같다)
		Site site = buildSite(existing.id(), existing.orgId(), command, energyMode);
		// 6) 번호가 이미 있으므로 저장은 덮어쓰기(수정)가 된다
		Site saved = siteRepository.save(site);
		// 7) 요청한 사람의 기업 이름을 찾는다 (못 찾으면 null — orgNameOf 참고)
		String orgName = orgNameOf(actor);
		// 8) 저장 결과 · 기업 이름 · 업종 이름을 묶어 돌려준다
		return viewOf(saved, orgName, industryName, energyMode);
	}

	/** 사업장을 삭제한다. 없는 번호와 다른 기업의 사업장은 똑같이 SITE_NOT_FOUND 로 거절한다. 기업 담당자이면서 소속 기업이 있어야 한다(AOP 가 확인). */
	@RequireRole(MemberRole.CORP)
	@RequireOrg
	@Transactional
	public void delete(Actor actor, long siteId) {
		// 1) 내 기업의 사업장인지 확인한다. 없거나 남의 사업장이면 여기서 SITE_NOT_FOUND 예외가 나고 삭제하지 않는다
		findOwnSite(actor, siteId);
		// 2) 같은 기업의 사업장일 때만 이 줄까지 온다. 저장소에서 지운다
		siteRepository.deleteById(siteId);
	}

	// 요청한 사람의 기업이 가진 사업장을 번호로 찾는다. 없는 번호와 남의 사업장은 구분하지 않고 똑같이 SITE_NOT_FOUND
	private Site findOwnSite(Actor actor, long siteId) {
		// 1) 번호로 찾는다. 없으면 빈 Optional 이 오고, 그러면 SITE_NOT_FOUND 예외를 던진다
		Site site = siteRepository.findById(siteId)
				.orElseThrow(() -> new CustomException(ErrorCode.SITE_NOT_FOUND));
		// 2) 사업장의 기업이 요청한 사람의 기업과 다르면(예: 사업장 기업 9, 요청자 기업 3) 없는 것처럼 SITE_NOT_FOUND 로 거절한다
		if (site.orgId() != actor.orgId()) {
			throw new CustomException(ErrorCode.SITE_NOT_FOUND);
		}
		// 3) 내 기업의 사업장이면 그대로 돌려준다
		return site;
	}

	// 요청한 사람의 소속 기업 이름을 찾는다. 이름을 못 찾아도 저장은 이미 끝났으므로 막지 않고 null 을 돌려준다
	private String orgNameOf(Actor actor) {
		// 예: 기업 3 이 있으면 Optional.of("테르전자") → "테르전자", 없으면 빈 Optional → null
		return organizations.nameOf(actor.orgId()).orElse(null);
	}

	// 업종 코드가 있으면 업종 표에서 이름을 찾는다. 코드가 없으면(null) 이름도 null
	private String industryNameOf(SiteCommand command) {
		// 코드가 없으면 확인할 것이 없으므로 null
		if (command.industryCode() == null) {
			return null;
		}
		// 예: code = "XX" 가 표에 없으면 빈 Optional 이 오고, 그러면 잘못된 요청(INVALID_REQUEST) 예외
		return industries.nameOf(command.industryCode())
				.orElseThrow(() -> new CustomException(ErrorCode.INVALID_REQUEST));
	}

	// 선택형 업종만 사용자 발전원을 저장하며, 저장할 코드가 기준표에 없으면 저장 전에 거절한다
	private String energySourceOf(SiteCommand command, EnergyMode energyMode) {
		String energySource = energyMode == null ? null : energyMode.selectedEnergySource(command.energySource());
		if (energySource != null && !energySources.exists(energySource)) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "발전원 코드가 올바르지 않습니다.");
		}
		return energySource;
	}

	// 목록용 업종 이름 찾기. 코드가 없으면 업종 표를 보지 않고 null, 표에 없는 코드여도 조회라서 막지 않고 null
	private String lookupIndustryName(String industryCode) {
		// 코드가 없으면 찾을 것이 없으므로 null (업종 표를 조회하지 않는다)
		if (industryCode == null) {
			return null;
		}
		// 예: code = "XX" 가 표에 없으면 빈 Optional → null (등록 · 수정과 달리 예외를 던지지 않는다)
		return industries.nameOf(industryCode).orElse(null);
	}

	// 저장할 입력은 바꾸지 않고 같은 조회에서 얻은 압력 근거와 현재 분류를 응답에만 붙인다.
	private SiteView viewOf(Site site, String orgName, String industryName, EnergyMode energyMode) {
		var region = site.regionCode() == null ? null
				: regions.hierarchies(List.of(site.regionCode())).get(site.regionCode());
		return viewOf(site, orgName, industryName, energyMode, region);
	}

	private SiteView viewOf(Site site, String orgName, String industryName, EnergyMode energyMode,
			RegionReference region) {
		var classification = site.industryCode() == null ? IndustryClassification.empty()
				: industries.classificationOf(site.industryCode()).orElseGet(IndustryClassification::empty);
		return new SiteView(site, orgName, industryName, energyMode,
				classification.pressureIsics(), classification.industryMapping(), region);
	}

	// 저장과 응답에 같은 처리 방식을 쓴다. 업종 미선택이면 처리 방식도 없다.
	private EnergyMode lookupEnergyMode(String industryCode) {
		return industryCode == null ? null : industries.energyModeOf(industryCode);
	}

	// 요청 값으로 사업장을 만든다. 영역이 있으면 계산한 대표점을 쓰고, 면적은 요청에 없을 때만 계산값을 쓴다
	private Site buildSite(Long id, long orgId, SiteCommand command, EnergyMode energyMode) {
		String energySource = energySourceOf(command, energyMode);
		// 1) 요청의 위도 · 경도 · 면적을 기본값으로 둔다 (영역이 없으면 이 값을 그대로 쓴다)
		//    Double 로 둔다: 영역이 있는 요청은 위도 · 경도가 비어(null) 올 수 있어, 여기서 double 로 풀면 NullPointerException 이 난다
		//    영역이 없으면 요청 변환(SiteRequest.toCommand)이 위도 · 경도가 있는지 이미 확인했다
		Double lat = command.lat();
		Double lng = command.lng();
		BigDecimal areaHa = command.areaHa();
		// 2) 영역이 있으면 계산기로 면적과 대표점을 구한다
		if (command.boundary() != null) {
			// 2-1) 예: 직사각형 영역이면 면적 12.34ha, 대표점(37.5667, 126.9790) 이 돌아온다
			//      선이 스스로 엇갈리거나 구역이 겹치는 등 도형으로 성립하지 않으면 계산 결과가 없고(빈 Optional), 사용자의 입력 잘못이므로 400 으로 거절한다
			GeometryMetrics metrics = geometryCalculator.measure(command.boundary())
					.orElseThrow(() -> new CustomException(ErrorCode.INVALID_REQUEST,
							"영역의 선이 서로 엇갈리거나 겹칩니다. 영역을 다시 그려 주세요."));
			// 2-2) 위도 · 경도는 요청값 대신 계산한 대표점을 쓴다
			lat = metrics.lat();
			lng = metrics.lng();
			// 2-3) 요청에 면적이 비어 있을 때만 계산한 면적을 쓴다 (있으면 요청값 유지)
			if (areaHa == null) {
				areaHa = metrics.areaHa();
			}
		}
		var region = regions.locate(lat, lng).orElse(null);
		if ((command.sidoCode() != null && (region == null || !command.sidoCode().equals(region.sidoCode())))
				|| (command.sggCode() != null && (region == null || !command.sggCode().equals(region.sggCode())))) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "선택한 시도·시군구가 사업장 위치와 일치하지 않습니다.");
		}
		// 3) 값을 묶어 사업장을 만든다
		try {
			return new Site(id, orgId, command.name(), lat, lng, command.industryCode(), areaHa,
					command.boundary(), energySource, command.activityNote(), command.processText(),
					command.scaleText(), command.materialText(), region == null ? null : region.regionCode());
		} catch (IllegalArgumentException e) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, e.getMessage());
		}
	}
}
