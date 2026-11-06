package kr.terre.domain.member.model;

import kr.terre.global.security.actor.MemberRole;

/** 회원 도메인 객체. 로그인 가능 여부 같은 업무 규칙을 여기에 둔다. */
public record Member(
		Long id,
		Long orgId,
		String email,
		String passwordHash,
		String name,
		MemberRole role,
		MemberStatus status,
		boolean onboarded,
		String department,
		UserType userType) {

	/** ACTIVE 상태만 로그인할 수 있다. */
	public boolean canLogin() {
		return status == MemberStatus.ACTIVE;
	}

	/** 기업 담당자(CORP)이고 소속 기업이 있어야 첫 설정을 할 수 있다. */
	public boolean canOnboard() {
		// 1) 역할이 CORP 이고 orgId 가 있으면 true (예: CORP + orgId=3 → true, ADMIN 또는 orgId=null → false)
		return role == MemberRole.CORP && orgId != null;
	}

	/** 첫 설정을 건너뛰어 마친 회원을 돌려준다. record 는 불변이라 새 객체를 만든다. */
	public Member skipOnboarding() {
		// 1) 사용자 유형 없이(null) 첫 설정을 마친 회원을 만들어 돌려준다
		return completeOnboarding(null);
	}

	/** 첫 설정을 마친 회원을 돌려준다. userType 은 null(유형 미정)이어도 된다. */
	public Member completeOnboarding(UserType userType) {
		// 1) onboarded 를 true, userType 을 받은 값으로 바꾸고 나머지 필드는 현재 값 그대로 새 Member 를 만든다
		return new Member(id, orgId, email, passwordHash, name, role, status, true, department, userType);
	}
}
