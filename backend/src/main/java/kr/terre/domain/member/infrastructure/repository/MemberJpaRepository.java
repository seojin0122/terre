package kr.terre.domain.member.infrastructure.repository;

import java.util.Optional;
import kr.terre.domain.member.infrastructure.entity.MemberEntity;
import kr.terre.domain.member.model.MemberRole;
import org.springframework.data.jpa.repository.JpaRepository;

/** 회원 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface MemberJpaRepository extends JpaRepository<MemberEntity, Long> {

	Optional<MemberEntity> findByEmailIgnoreCase(String email);

	boolean existsByRole(MemberRole role);
}
