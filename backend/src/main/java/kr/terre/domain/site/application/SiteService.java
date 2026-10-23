package kr.terre.domain.site.application;

import kr.terre.domain.site.model.ActorLookup;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import kr.terre.domain.site.model.SiteRepository;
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

	/** 사업장을 등록한다. */
	public SiteView register(long memberId, SiteCommand command) {
		throw new UnsupportedOperationException();
	}
}
