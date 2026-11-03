package kr.terre.domain.reference.infrastructure.repository;

import java.util.List;
import kr.terre.domain.reference.infrastructure.entity.EnergySourceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 발전원 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface EnergySourceJpaRepository extends JpaRepository<EnergySourceEntity, String> {

	/** 정렬 순서(sort)대로 발전원을 전부 읽는다. */
	List<EnergySourceEntity> findAllByOrderBySort();
}
