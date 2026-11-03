package kr.terre.domain.assessment.infrastructure.repository;

import java.util.Optional;
import kr.terre.domain.assessment.infrastructure.entity.AssessmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 진단 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface AssessmentJpaRepository extends JpaRepository<AssessmentEntity, Long> {

	// 사업장의 가장 최근 진단(번호가 가장 큰 행)을 찾는다. 한 번도 저장한 적 없으면 빈 Optional
	Optional<AssessmentEntity> findFirstBySiteIdOrderByIdDesc(long siteId);
}
