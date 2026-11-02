package kr.terre.domain.reference.infrastructure.repository;

import java.util.List;
import kr.terre.domain.reference.infrastructure.entity.PressureTypeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 압력 종류 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface PressureTypeJpaRepository extends JpaRepository<PressureTypeEntity, String> {

	List<PressureTypeEntity> findAllBySchemeOrderBySort(String scheme);
}
