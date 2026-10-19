package kr.terre.domain.reference.infrastructure.repository;

import kr.terre.domain.reference.infrastructure.entity.LocationLevelEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 위치 민감도 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface LocationLevelJpaRepository extends JpaRepository<LocationLevelEntity, String> {
}
