package kr.terre.domain.site.infrastructure.repository;

import java.util.List;
import kr.terre.domain.site.infrastructure.entity.SiteEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 사업장 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface SiteJpaRepository extends JpaRepository<SiteEntity, Long> {

	// 메서드 이름이 곧 질의다: 기업 번호가 같은 사업장을 번호 오름차순으로 읽는다 (삭제 표시된 줄은 @SoftDelete 가 알아서 거른다)
	List<SiteEntity> findAllByOrgIdOrderByIdAsc(long orgId);

	// 위치 민감도·확인 우선 그룹별 이슈 수 네 칸만 갱신한다(다른 칸은 손대지 않아 input_revision 트리거가 안 움직인다)
	@Modifying
	@Query("UPDATE SiteEntity s SET s.locationLevel = :locationLevel, s.priorityFirst = :priorityFirst, "
			+ "s.priorityCheck = :priorityCheck, s.priorityRef = :priorityRef WHERE s.id = :id")
	void updateDiagnosisSummary(@Param("id") long id, @Param("locationLevel") String locationLevel,
			@Param("priorityFirst") int priorityFirst, @Param("priorityCheck") int priorityCheck,
			@Param("priorityRef") int priorityRef);
}
