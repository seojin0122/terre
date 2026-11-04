package kr.terre.domain.disclosure.infrastructure.repository;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.disclosure.infrastructure.entity.IndicatorEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 공시 지표 (대조표 07) 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface IndicatorJpaRepository extends JpaRepository<IndicatorEntity, Long> {

	/** 지금 쓰는(active) 지표 한 줄. */
	Optional<IndicatorEntity> findByIdAndActiveTrue(long id);

	/** 공시 기준 코드 하나에 속한, 지금 쓰는(active) 지표 전체를 대조표 순서(정렬 번호·번호 순)로 돌려준다. */
	List<IndicatorEntity> findByFrameworkCodeAndActiveTrueOrderBySortAscIdAsc(String frameworkCode);

	/** 그 채우는 방법(evidence_rule)에 속한, 지금 쓰는(active) 지표 전체를 번호 순으로 돌려준다. */
	List<IndicatorEntity> findByEvidenceRuleAndActiveTrueOrderByIdAsc(String evidenceRule);
}
