package kr.terre.domain.evidence.infrastructure.repository;

import kr.terre.domain.evidence.infrastructure.entity.IndicatorExplanationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 못 채운 이유 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface IndicatorExplanationJpaRepository extends JpaRepository<IndicatorExplanationEntity, Long> {
}
