package kr.terre.domain.reference.infrastructure.repository;

import java.util.List;
import kr.terre.domain.reference.model.EnergySource;
import kr.terre.domain.reference.model.EnergySourceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 발전원 저장소 포트의 JPA 구현(어댑터). 변환만 하고 업무 판단은 하지 않는다. */
@Component
@RequiredArgsConstructor
class EnergySourceRepositoryAdapter implements EnergySourceRepository {

	// 발전원 표의 Spring Data 저장소
	private final EnergySourceJpaRepository jpa;

	@Override
	public boolean existsByCode(String code) {
		// 코드가 기본키라 existsById 로 확인한다. 있으면 true, 없으면 false
		return jpa.existsById(code);
	}

	@Override
	public List<EnergySource> findAll() {
		// 정렬 순서대로 읽은 엔티티를 도메인 값(EnergySource)으로 바꿔서 돌려준다
		return jpa.findAllByOrderBySort().stream()
				.map(entity -> new EnergySource(entity.getCode(), entity.getName()))
				.toList();
	}
}
