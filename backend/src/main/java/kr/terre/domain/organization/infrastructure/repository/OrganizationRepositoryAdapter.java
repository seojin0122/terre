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

	@Override
	public long create(String name) {
		// 1) 이름만 채운 엔티티를 만든다(플랜 FREE · 계약 NONE 은 엔티티 기본값)
		OrganizationEntity entity = OrganizationEntity.builder().name(name).build();
		// 2) 저장하면 DB 가 번호를 매겨 준 엔티티가 돌아온다
		OrganizationEntity saved = organizationJpaRepository.save(entity);
		// 3) 새 기업 번호만 돌려준다
		return saved.getId();
	}
}
