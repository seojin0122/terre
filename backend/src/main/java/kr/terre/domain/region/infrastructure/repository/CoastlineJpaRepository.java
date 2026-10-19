package kr.terre.domain.region.infrastructure.repository;

import kr.terre.domain.region.infrastructure.entity.CoastlineEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 해안선 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface CoastlineJpaRepository extends JpaRepository<CoastlineEntity, Integer> {
}
