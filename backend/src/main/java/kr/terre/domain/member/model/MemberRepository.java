package kr.terre.domain.member.model;

import java.util.Optional;

/** 회원 저장소 포트. 구현은 infrastructure 가 맡는다. */
public interface MemberRepository {

	Optional<Member> findByEmail(String email);

	Optional<Member> findById(long id);

	/** 해당 역할의 회원이 하나라도 있는지. */
	boolean existsByRole(MemberRole role);

	Member save(Member member);
}
