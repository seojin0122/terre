package kr.terre.domain.region.infrastructure.repository;

import java.util.Collection;
import java.util.List;
import kr.terre.domain.region.model.RegionElevation;
import kr.terre.domain.region.model.RegionElevationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/** 저장된 고도 수치를 보정하거나 합산하지 않고 도메인 값으로 옮긴다. */
@Repository
@RequiredArgsConstructor
class JpaRegionElevationRepository implements RegionElevationRepository {

	private final RegionElevationJpaRepository jpa;

	@Override
	public List<RegionElevation> findByRegionCodes(Collection<String> regionCodes) {
		if (regionCodes.isEmpty()) {
			return List.of();
		}
		return jpa.findAllById(regionCodes.stream().distinct().toList()).stream()
				.map(entity -> new RegionElevation(entity.getRegionCode(), entity.getMinM(), entity.getMaxM(),
						entity.getMeanM(), entity.getCells(), entity.getSource()))
				.toList();
	}
}
