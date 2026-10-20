package kr.terre.domain.member.model;

/** 회원 도메인 객체. 로그인 가능 여부 같은 업무 규칙을 여기에 둔다. */
public record Member(
		Long id,
		Long orgId,
		String email,
		String passwordHash,
		String name,
		MemberRole role,
		MemberStatus status,
		boolean onboarded) {

	/** ACTIVE 상태만 로그인할 수 있다. */
	public boolean canLogin() {
		return status == MemberStatus.ACTIVE;
	}
}
