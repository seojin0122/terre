package kr.terre.domain.reference.infrastructure.repository;

import java.util.List;
import kr.terre.domain.reference.model.PressureType;
import kr.terre.domain.reference.model.PressureTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class PressureTypeRepositoryAdapter implements PressureTypeRepository {

	private final PressureTypeJpaRepository jpa;

	@Override
	public List<PressureType> findAllOrderedBySort() {
		return jpa.findAllByOrderBySort().stream()
				.map(e -> new PressureType(e.getCode(), e.getName(), e.getDriver()))
				.toList();
	}
}
