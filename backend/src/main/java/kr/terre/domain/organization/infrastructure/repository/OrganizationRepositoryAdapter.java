package kr.terre.domain.organization.infrastructure.repository;

import java.util.Optional;
import kr.terre.domain.organization.infrastructure.entity.OrganizationEntity;
import kr.terre.domain.organization.model.OrganizationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/** 기관 저장소 포트의 JPA 구현(어댑터). 엔티티에서 필요한 값만 꺼내 돌려준다. */
@Repository
@RequiredArgsConstructor
class OrganizationRepositoryAdapter implements OrganizationRepository {

	private final OrganizationJpaRepository organizationJpaRepository;

	@Override
	public Optional<String> findNameById(long orgId) {
		return organizationJpaRepository.findById(orgId).map(OrganizationEntity::getName);
	}
}
