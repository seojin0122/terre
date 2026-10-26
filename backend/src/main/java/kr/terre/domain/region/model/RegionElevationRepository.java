package kr.terre.domain.region.model;

import java.util.Collection;
import java.util.List;

/** 지역 고도 조회 포트. 구현은 infrastructure에 둔다. */
public interface RegionElevationRepository {

	/** 없는 행은 생략하고 0칸인 행도 반환한다. 중복 코드는 한 번만 조회하며 결과 순서는 보장하지 않는다. */
	List<RegionElevation> findByRegionCodes(Collection<String> regionCodes);
}
