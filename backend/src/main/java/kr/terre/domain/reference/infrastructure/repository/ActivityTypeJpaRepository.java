package kr.terre.domain.reference.infrastructure.repository;

import kr.terre.domain.reference.infrastructure.entity.ActivityTypeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 보전 · 복원 활동 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface ActivityTypeJpaRepository extends JpaRepository<ActivityTypeEntity, String> {
}
