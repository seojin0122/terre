package kr.terre.domain.member.infrastructure.repository;

import java.util.Optional;
import kr.terre.domain.member.infrastructure.entity.MemberEntity;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.domain.member.model.MemberRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/** 회원 저장소 포트의 JPA 구현(어댑터). 엔티티 ↔ 도메인 Member 변환만 맡는다. */
@Repository
@RequiredArgsConstructor
class MemberRepositoryAdapter implements MemberRepository {

	private final MemberJpaRepository memberJpaRepository;

	@Override
	public Optional<Member> findByEmail(String email) {
		return memberJpaRepository.findByEmailIgnoreCase(email).map(MemberRepositoryAdapter::toDomain);
	}

	@Override
	public Optional<Member> findById(long id) {
		return memberJpaRepository.findById(id).map(MemberRepositoryAdapter::toDomain);
	}

	@Override
	public boolean existsByRole(MemberRole role) {
		return memberJpaRepository.existsByRole(role);
	}

	@Override
	public Member save(Member member) {
		throw new UnsupportedOperationException();
	}

	private static Member toDomain(MemberEntity e) {
		return new Member(e.getId(), e.getOrgId(), e.getEmail(), e.getPasswordHash(), e.getName(), e.getRole(),
				e.getStatus(), e.getOnboardedAt() != null);
	}
}
