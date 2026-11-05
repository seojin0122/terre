package kr.terre.domain.member.infrastructure.repository;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.Optional;
import kr.terre.domain.member.infrastructure.entity.MemberEntity;
import kr.terre.domain.member.model.DuplicateEmailException;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.MemberRole;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;

/** 회원 저장소 포트의 JPA 구현(어댑터). 엔티티 ↔ 도메인 Member 변환만 맡는다. */
@Repository
@RequiredArgsConstructor
class MemberRepositoryAdapter implements MemberRepository {

	// 유니크 제약 위반의 표준 SQLState (제약 이름에 기대지 않으려고 이 값으로 구분한다)
	// SQLState 목록: https://www.postgresql.org/docs/current/errcodes-appendix.html (23505 = unique_violation)
	private static final String UNIQUE_VIOLATION = "23505";

	private final MemberJpaRepository memberJpaRepository;
	// 잠금 대기 시간을 이 트랜잭션에서만 줄이는 데 쓴다(PostgreSQL 은 JPA 의 잠금 대기 힌트를 지원하지 않는다)
	private final EntityManager entityManager;

	@Override
	public Optional<Member> findByEmail(String email) {
		return memberJpaRepository.findByEmailIgnoreCase(email).map(MemberRepositoryAdapter::toDomain);
	}

	@Override
	public Optional<Member> findById(long id) {
		return memberJpaRepository.findById(id).map(MemberRepositoryAdapter::toDomain);
	}

	@Override
	public Optional<Member> findByIdForUpdate(long id) {
		// 1) 잠금을 기다리는 시간을 이 트랜잭션에서만 3초로 제한한다. 앞 요청이 멈춰도 뒤 요청이 DB 커넥션을 쥔 채 끝없이 기다리지 않고,
		//    시간이 지나면 잠금 실패 예외(DataAccessException)가 되어 503 으로 답한다. (set_config 의 true 는 트랜잭션이 끝나면 되돌린다는 뜻)
		entityManager.createNativeQuery("select set_config('lock_timeout', '3s', true)").getSingleResult();
		// 2) 행을 잠그고 읽은 뒤 도메인 Member 로 바꾼다(없으면 빈 Optional)
		return memberJpaRepository.findByIdForUpdate(id).map(MemberRepositoryAdapter::toDomain);
	}

	@Override
	public boolean existsByRole(MemberRole role) {
		return memberJpaRepository.existsByRole(role);
	}

	@Override
	public Member save(Member member) {
		// 1) 새 회원이면 flush 까지 해서 유니크 위반을 이 자리에서 드러내고, 중복 이메일이면 도메인 예외로 바꾼다
		if (member.id() == null) {
			try {
				// saveAndFlush: IDENTITY 라 INSERT 가 바로 나가지만, id 전략이 바뀌어도 이 자리에서 위반이 드러나게 flush 한다
				return toDomain(memberJpaRepository.saveAndFlush(newEntity(member)));
			} catch (DataIntegrityViolationException e) {
				// 새 회원 INSERT 에서 나는 유니크 위반(SQLState 23505)은 이메일 중복뿐이라고 본다(member 에 다른 유니크 제약이 생기면 다시 봐야 한다).
				// not null · FK 등 다른 제약 위반은 그대로 던진다
				if (e.getCause() instanceof ConstraintViolationException cve && UNIQUE_VIOLATION.equals(cve.getSQLState())) {
					throw new DuplicateEmailException();
				}
				throw e;
			}
		}
		// 2) 기존 회원: 읽어 와 갱신한다(이전 동작 그대로, 별도 flush 없음)
		MemberEntity saved = memberJpaRepository.save(updatedEntity(member));
		// 3) 도메인 Member 로 바꿔 돌려준다
		return toDomain(saved);
	}

	private MemberEntity newEntity(Member m) {
		// 새 회원: onboarded=false 면 onboardedAt 은 null, true 면 지금 시각
		return MemberEntity.builder().orgId(m.orgId()).email(m.email()).passwordHash(m.passwordHash())
				.name(m.name()).department(m.department()).role(m.role()).status(m.status())
				.userType(m.userType()).onboardedAt(m.onboarded() ? OffsetDateTime.now() : null).build();
	}

	private MemberEntity updatedEntity(Member m) {
		// 1) 기존 엔티티를 번호로 읽는다. 없으면 잘못된 호출이라 예외
		MemberEntity entity = memberJpaRepository.findById(m.id())
				.orElseThrow(() -> new IllegalStateException("저장할 회원을 찾을 수 없습니다. id=" + m.id()));
		// 2) 첫 설정 시각: 안 마쳤으면 null, 이미 시각이 있으면 유지, 처음 마치는 거면 지금
		OffsetDateTime onboardedAt = !m.onboarded() ? null
				: entity.getOnboardedAt() != null ? entity.getOnboardedAt() : OffsetDateTime.now();
		// 3) 바뀐 값을 엔티티에 반영한다
		entity.updateFrom(m.orgId(), m.email(), m.passwordHash(), m.name(), m.department(), m.role(), m.status(),
				m.userType(), onboardedAt);
		return entity;
	}

	private static Member toDomain(MemberEntity e) {
		return new Member(e.getId(), e.getOrgId(), e.getEmail(), e.getPasswordHash(), e.getName(), e.getRole(),
				e.getStatus(), e.getOnboardedAt() != null, e.getDepartment(), e.getUserType());
	}
}
