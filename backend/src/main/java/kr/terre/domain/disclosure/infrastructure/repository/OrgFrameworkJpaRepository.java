package kr.terre.domain.disclosure.infrastructure.repository;

import java.util.Collection;
import java.util.List;
import kr.terre.domain.disclosure.infrastructure.entity.FrameworkEntity;
import kr.terre.domain.disclosure.infrastructure.entity.OrgFrameworkEntity;
import kr.terre.domain.disclosure.infrastructure.entity.OrgFrameworkId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 기업별 공시 기준 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface OrgFrameworkJpaRepository extends JpaRepository<OrgFrameworkEntity, OrgFrameworkId> {

	/** 기업의 공시 기준 중 keep 에 없는 줄을 지우고 지운 줄 수를 돌려준다. keep 은 비어 있지 않아야 한다. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from OrgFrameworkEntity o where o.id.orgId = :orgId and o.id.frameworkCode not in :keep")
	int deleteByOrgIdExcept(@Param("orgId") long orgId, @Param("keep") Collection<String> keep);

	/** 기업에 저장돼 있는 공시 기준 코드들. */
	@Query("select o.id.frameworkCode from OrgFrameworkEntity o where o.id.orgId = :orgId")
	List<String> findCodesByOrgId(@Param("orgId") long orgId);

	/** 기업이 고른 공시 기준의 기준표 줄들. 정렬 순서(sort), 같으면 코드 순이다. */
	@Query("""
			select f from FrameworkEntity f
			where f.code in (select o.id.frameworkCode from OrgFrameworkEntity o where o.id.orgId = :orgId)
			order by f.sort, f.code""")
	List<FrameworkEntity> findFrameworksByOrgId(@Param("orgId") long orgId);
}
