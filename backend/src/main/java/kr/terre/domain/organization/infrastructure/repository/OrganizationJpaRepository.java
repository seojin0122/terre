package kr.terre.domain.organization.infrastructure.repository;

import kr.terre.domain.organization.infrastructure.entity.OrganizationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 기업 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface OrganizationJpaRepository extends JpaRepository<OrganizationEntity, Long> {
}
