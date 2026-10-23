package kr.terre.domain.site.infrastructure.repository;

import java.util.List;
import kr.terre.domain.site.infrastructure.entity.SiteEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 사업장 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface SiteJpaRepository extends JpaRepository<SiteEntity, Long> {

	// 메서드 이름이 곧 질의다: 기업 번호가 같은 사업장을 번호 오름차순으로 읽는다 (삭제 표시된 줄은 @SoftDelete 가 알아서 거른다)
	List<SiteEntity> findAllByOrgIdOrderByIdAsc(long orgId);
}
