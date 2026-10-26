package kr.terre.domain.reference.infrastructure.repository;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.reference.infrastructure.entity.IndustryEntity;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 업종 저장소 포트의 JPA 구현(어댑터). 엔티티에서 도메인이 쓰는 값으로 바꿔 돌려준다. */
@Component
@RequiredArgsConstructor
class IndustryRepositoryAdapter implements IndustryRepository {

	private final IndustryJpaRepository jpa;

	@Override
	public Optional<String> findNameByCode(String code) {
		// 코드가 기본키라 findById 로 찾는다. 있으면 엔티티에서 이름만 꺼낸다
		return jpa.findById(code).map(IndustryEntity::getName);
	}

	@Override
	public Optional<String> findEnergyModeByCode(String code) {
		return jpa.findById(code).map(IndustryEntity::getEnergyMode);
	}

	@Override
	public List<IndustryMatch> search(String keyword, int limit) {
		// 뼈대: 아직 구현하지 않았다 (GREEN 단계에서 코드 · 이름 · 국제 업종 이름으로 찾고 국제 업종을 묶어 돌려준다)
		throw new UnsupportedOperationException();
	}
}
