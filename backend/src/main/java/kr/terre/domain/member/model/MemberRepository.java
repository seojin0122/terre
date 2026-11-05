package kr.terre.domain.member.model;

import java.util.Optional;
import kr.terre.global.security.actor.MemberRole;

/** 회원 저장소 포트. 구현은 infrastructure 가 맡는다. */
public interface MemberRepository {

	Optional<Member> findByEmail(String email);

	Optional<Member> findById(long id);

	/** 같은 트랜잭션이 끝날 때까지 이 회원 행을 잠그고 읽는다. 같은 회원을 동시에 처리하는 요청은 잠금이 풀릴 때까지 기다린다. */
	Optional<Member> findByIdForUpdate(long id);

	/** 해당 역할의 회원이 하나라도 있는지. */
	boolean existsByRole(MemberRole role);

	/**
	 * 회원을 저장하고 번호가 매겨진 회원을 돌려준다.
	 *
	 * @throws DuplicateEmailException 새 회원의 이메일이 이미 있어(DB 유니크 위반) 저장할 수 없을 때
	 */
	Member save(Member member);
}
