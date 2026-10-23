package kr.terre.domain.site.application;

import java.math.BigDecimal;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.site.model.ActorLookup;
import kr.terre.domain.site.model.GeometryMetrics;
import kr.terre.domain.site.model.IndustryCatalog;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteActor;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 사업장 유스케이스. */
@Service
@RequiredArgsConstructor
public class SiteService {

	// 회원 정보를 얻는 포트.
	private final ActorLookup actorLookup;
	// 영역의 면적과 대표점을 계산하는 포트.
	private final SiteGeometryCalculator geometryCalculator;
	// 사업장 저장소 포트.
	private final SiteRepository siteRepository;
	// 업종 코드가 업종 표에 있는지 확인하는 포트.
	private final IndustryCatalog industries;

	/** 사업장을 등록한다. 기업 담당자(CORP)만 부를 수 있다(권한은 AOP 가 확인한다). */
	@RequireRole(MemberRole.CORP)
	public SiteView register(long memberId, SiteCommand command) {
		// 1) 회원을 확인한다 (기업 담당자가 아니면 권한 없음 예외)
		SiteActor actor = requireOrgActor(memberId);
		// 2) 업종 코드를 확인하고 업종 이름을 얻는다 (표에 없으면 잘못된 요청 예외)
		String industryName = industryNameOf(command);
		// 3) 기업은 요청이 아니라 회원의 소속 기업으로 정해 사업장을 만든다 (아직 저장 전이라 번호는 null)
		Site site = buildSite(null, actor.orgId(), command);
		// 4) 저장하면 번호가 붙은 저장 결과가 돌아온다
		Site saved = siteRepository.save(site);
		// 5) 저장 결과, 기업 이름, 업종 이름을 묶어 돌려준다
		return new SiteView(saved, actor.orgName(), industryName);
	}

	/** 사업장을 수정한다. 없는 번호와 다른 기업의 사업장은 구분하지 않고 똑같이 SITE_NOT_FOUND 로 거절한다. */
	@RequireRole(MemberRole.CORP)
	public SiteView update(long memberId, long siteId, SiteCommand command) {
		// 1) 회원을 확인한다 (기업 담당자가 아니면 권한 없음 예외)
		SiteActor actor = requireOrgActor(memberId);
		// 2) 사업장을 번호로 찾는다. 없으면 빈 Optional 이 오고, 그러면 SITE_NOT_FOUND 예외를 던진다
		Site existing = siteRepository.findById(siteId)
				.orElseThrow(() -> new CustomException(ErrorCode.SITE_NOT_FOUND));
		// 3) 사업장의 기업이 회원의 기업과 다르면(남의 사업장) 없는 것처럼 똑같이 SITE_NOT_FOUND 로 거절한다
		if (existing.orgId() != actor.orgId()) {
			throw new CustomException(ErrorCode.SITE_NOT_FOUND);
		}
		// 4) 업종 코드를 확인하고 업종 이름을 얻는다 (표에 없으면 잘못된 요청 예외)
		String industryName = industryNameOf(command);
		// 5) 같은 번호 · 같은 기업으로 새 값을 담은 사업장을 만든다 (대표점 · 면적 계산 규칙은 등록과 같다)
		Site site = buildSite(existing.id(), existing.orgId(), command);
		// 6) 번호가 이미 있으므로 저장은 덮어쓰기(수정)가 된다
		Site saved = siteRepository.save(site);
		// 7) 저장 결과, 기업 이름, 업종 이름을 묶어 돌려준다
		return new SiteView(saved, actor.orgName(), industryName);
	}

	// 회원을 찾아 "소속 기업이 있음" 인지 확인한다. 기업 담당자(CORP)인지는 AOP(@RequireRole)가 이미 확인했다. 아니면 권한 없음(FORBIDDEN) 예외
	private SiteActor requireOrgActor(long memberId) {
		// 회원이 없으면 빈 Optional 이 오고, 그러면 FORBIDDEN
		SiteActor actor = actorLookup.find(memberId)
				.orElseThrow(() -> new CustomException(ErrorCode.FORBIDDEN));
		// 소속 기업이 없으면 FORBIDDEN
		if (actor.orgId() == null) {
			throw new CustomException(ErrorCode.FORBIDDEN);
		}
		// 통과하면 회원을 돌려준다
		return actor;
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

	// 요청 값으로 사업장을 만든다. 영역이 있으면 계산한 대표점을 쓰고, 면적은 요청에 없을 때만 계산값을 쓴다
	private Site buildSite(Long id, long orgId, SiteCommand command) {
		// 1) 요청의 위도 · 경도 · 면적을 기본값으로 둔다 (영역이 없으면 이 값을 그대로 쓴다)
		double lat = command.lat();
		double lng = command.lng();
		BigDecimal areaHa = command.areaHa();
		// 2) 영역이 있으면 계산기로 면적과 대표점을 구한다
		if (command.boundary() != null) {
			// 2-1) 예: 직사각형 영역이면 면적 12.34ha, 대표점(37.5667, 126.9790) 이 돌아온다
			GeometryMetrics metrics = geometryCalculator.measure(command.boundary());
			// 2-2) 위도 · 경도는 요청값 대신 계산한 대표점을 쓴다
			lat = metrics.lat();
			lng = metrics.lng();
			// 2-3) 요청에 면적이 비어 있을 때만 계산한 면적을 쓴다 (있으면 요청값 유지)
			if (areaHa == null) {
				areaHa = metrics.areaHa();
			}
		}
		// 3) 값을 묶어 사업장을 만든다
		return new Site(id, orgId, command.name(), lat, lng, command.industryCode(), areaHa,
				command.boundary(), command.energySource(), command.activityNote(), command.processText(),
				command.scaleText(), command.materialText());
	}
}
