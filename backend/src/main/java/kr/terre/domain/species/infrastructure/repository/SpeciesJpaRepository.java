package kr.terre.domain.species.infrastructure.repository;

import kr.terre.domain.species.infrastructure.entity.SpeciesEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 생물종 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface SpeciesJpaRepository extends JpaRepository<SpeciesEntity, String> {
}
