package kr.terre.domain.member.infrastructure.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import kr.terre.domain.member.infrastructure.entity.MemberEntity;
import kr.terre.global.security.actor.MemberRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 회원 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface MemberJpaRepository extends JpaRepository<MemberEntity, Long> {

	Optional<MemberEntity> findByEmailIgnoreCase(String email);

	boolean existsByRole(MemberRole role);

	// 행 잠금 조회: PESSIMISTIC_WRITE 는 SQL 의 "select ... for update" 로 나가서, 트랜잭션이 끝날 때까지 다른 요청이 같은 행을 못 잠근다
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select m from MemberEntity m where m.id = :id")
	Optional<MemberEntity> findByIdForUpdate(@Param("id") long id);
}
