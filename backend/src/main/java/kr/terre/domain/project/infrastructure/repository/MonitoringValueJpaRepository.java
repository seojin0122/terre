package kr.terre.domain.project.infrastructure.repository;

import kr.terre.domain.project.infrastructure.entity.MonitoringValueEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 모니터링 측정값 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface MonitoringValueJpaRepository extends JpaRepository<MonitoringValueEntity, Long> {
}
