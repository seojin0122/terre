package kr.terre.domain.reference.infrastructure.repository;

import java.util.List;
import kr.terre.domain.reference.model.PressureType;
import kr.terre.domain.reference.model.PressureTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class PressureTypeRepositoryAdapter implements PressureTypeRepository {

	// 진단 입력 기준·계산에 쓰는 압력 기준 분류 체계. pressure_type 에는 다른 체계(BASIC 등)도 섞여 있을 수 있어 걸러야 한다.
	private static final String ENCORE_SCHEME = "ENCORE";

	private final PressureTypeJpaRepository jpa;

	@Override
	public List<PressureType> findAllOrderedBySort() {
		return jpa.findAllBySchemeOrderBySort(ENCORE_SCHEME).stream()
				.map(e -> new PressureType(e.getCode(), e.getName(), e.getDriver()))
				.toList();
	}
}
