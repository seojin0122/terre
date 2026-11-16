package kr.terre.domain.disclosure.infrastructure.repository;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.disclosure.infrastructure.entity.IndicatorEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 공시 지표 (대조표 07) 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface IndicatorJpaRepository extends JpaRepository<IndicatorEntity, Long> {

    /** 엔티티 캐시 대신 잠근 행의 최신 값을 읽는다. 카탈로그 upsert·비활성화도 이 잠금이 끝난 뒤 적용된다. */
    @Query(value = """
            SELECT id, framework_code AS "frameworkCode", code, name,
                   coalesce(required_data,'') || chr(10) || coalesce(summary,'') AS requirements,
                   coalesce(disclosure_name,name) AS "disclosureName", evidence_rule AS "evidenceRule",
                   input_type AS "inputType", site_scoped AS "siteScoped"
            FROM indicator WHERE id=:id AND active FOR SHARE
            """, nativeQuery = true)
    Optional<ApprovalDefinitionRow> lockActiveApprovalDefinition(@Param("id") long id);

    interface ApprovalDefinitionRow {
        long getId();
        String getFrameworkCode();
        String getCode();
        String getName();
        String getRequirements();
        String getDisclosureName();
        String getEvidenceRule();
        String getInputType();
        boolean getSiteScoped();
    }

	/** 지금 쓰는(active) 지표 한 줄. */
	Optional<IndicatorEntity> findByIdAndActiveTrue(long id);

	/** 공시 기준 코드 하나에 속한, 지금 쓰는(active) 지표 전체를 대조표 순서(정렬 번호·번호 순)로 돌려준다. */
	List<IndicatorEntity> findByFrameworkCodeAndActiveTrueOrderBySortAscIdAsc(String frameworkCode);

	/** 그 채우는 방법(evidence_rule)에 속한, 지금 쓰는(active) 지표 전체를 번호 순으로 돌려준다. */
	List<IndicatorEntity> findByEvidenceRuleAndActiveTrueOrderByIdAsc(String evidenceRule);
}
