package kr.terre.domain.reference.infrastructure.repository;

import kr.terre.domain.reference.infrastructure.entity.IndustryPressureEntity;
import kr.terre.domain.reference.infrastructure.entity.IndustryPressureId;
import org.springframework.data.jpa.repository.JpaRepository;

/** 업종별 압력 (대조표 1) 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface IndustryPressureJpaRepository extends JpaRepository<IndustryPressureEntity, IndustryPressureId> {
}
