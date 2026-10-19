package kr.terre.domain.reference.infrastructure.repository;

import kr.terre.domain.reference.infrastructure.entity.PriorityMatrixEntity;
import kr.terre.domain.reference.infrastructure.entity.PriorityMatrixId;
import org.springframework.data.jpa.repository.JpaRepository;

/** 그룹 판정표 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface PriorityMatrixJpaRepository extends JpaRepository<PriorityMatrixEntity, PriorityMatrixId> {
}
