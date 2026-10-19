package kr.terre.domain.reference.infrastructure.repository;

import kr.terre.domain.reference.infrastructure.entity.PriorityGroupEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 확인 우선 그룹 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface PriorityGroupJpaRepository extends JpaRepository<PriorityGroupEntity, String> {
}
