package kr.terre.domain.site.application;

import java.math.BigDecimal;
import kr.terre.domain.site.model.ActorLookup;
import kr.terre.domain.site.model.GeometryMetrics;
import kr.terre.domain.site.model.IndustryCatalog;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteActor;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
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

	/** 사업장을 등록한다. */
	public SiteView register(long memberId, SiteCommand command) {
		// 1) 회원을 찾는다. 없으면 빈 Optional 이 오고, 그러면 권한 없음(FORBIDDEN) 예외를 던진다
		SiteActor actor = actorLookup.find(memberId)
				.orElseThrow(() -> new CustomException(ErrorCode.FORBIDDEN));
		// 2) 기업 담당자("CORP")가 아니거나 소속 기업이 없으면 권한 없음 예외를 던진다
		if (!"CORP".equals(actor.role()) || actor.orgId() == null) {
			throw new CustomException(ErrorCode.FORBIDDEN);
		}
		// 3) 업종 코드가 있으면 업종 표에서 이름을 찾는다. 코드가 없으면(null) 업종 이름도 null
		String industryName = null;
		if (command.industryCode() != null) {
			// 3-1) 예: code = "XX" 가 표에 없으면 빈 Optional 이 오고, 그러면 잘못된 요청(INVALID_REQUEST) 예외로 저장 전에 거절한다
			industryName = industries.nameOf(command.industryCode())
					.orElseThrow(() -> new CustomException(ErrorCode.INVALID_REQUEST));
		}
		// 4) 요청의 위도·경도·면적을 기본값으로 둔다 (영역이 없으면 이 값을 그대로 쓴다)
		double lat = command.lat();
		double lng = command.lng();
		BigDecimal areaHa = command.areaHa();
		// 5) 영역이 있으면 계산기로 면적과 대표점을 구한다
		if (command.boundary() != null) {
			// 5-1) 예: 직사각형 영역이면 면적 12.34ha, 대표점(37.5667, 126.9790) 이 돌아온다
			GeometryMetrics metrics = geometryCalculator.measure(command.boundary());
			// 5-2) 위도·경도는 요청값 대신 계산한 대표점을 쓴다
			lat = metrics.lat();
			lng = metrics.lng();
			// 5-3) 요청에 면적이 비어 있을 때만 계산한 면적을 쓴다 (있으면 요청값 유지)
			if (areaHa == null) {
				areaHa = metrics.areaHa();
			}
		}
		// 6) 기업은 요청이 아니라 회원의 소속 기업으로 정해 사업장을 만든다 (아직 저장 전이라 번호는 null)
		Site site = new Site(null, actor.orgId(), command.name(), lat, lng, command.industryCode(), areaHa,
				command.boundary(), command.energySource(), command.activityNote(), command.processText(),
				command.scaleText(), command.materialText());
		// 7) 저장하면 번호가 붙은 저장 결과가 돌아온다
		Site saved = siteRepository.save(site);
		// 8) 저장 결과, 기업 이름, 업종 이름을 묶어 돌려준다
		return new SiteView(saved, actor.orgName(), industryName);
	}

	/** 사업장을 수정한다. */
	public SiteView update(long memberId, long siteId, SiteCommand command) {
		// 뼈대: 구현은 GREEN 단계에서 한다
		throw new UnsupportedOperationException();
	}
}
