package kr.terre.domain.species.infrastructure.repository;

import kr.terre.domain.species.infrastructure.entity.SpeciesObservationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 종 관측 기록 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface SpeciesObservationJpaRepository extends JpaRepository<SpeciesObservationEntity, Long> {
}
