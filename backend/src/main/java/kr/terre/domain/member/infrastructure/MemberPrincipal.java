package kr.terre.domain.member.infrastructure;

import java.util.Collection;
import java.util.List;
import kr.terre.domain.member.model.Member;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/** 인증된 회원을 Spring Security 에 담는 UserDetails. 계정 상태 판단은 업무 규칙(Member)에 맡긴다. */
@RequiredArgsConstructor
// 상태(PENDING/DISABLED)는 비밀번호 확인 뒤 LoginService 가 판단하므로 isEnabled 등을 재정의하지 말 것.
public class MemberPrincipal implements UserDetails {

	private final Member member;

	public Member member() {
		return member;
	}

	@Override
	public Collection<? extends GrantedAuthority> getAuthorities() {
		return List.of();
	}

	@Override
	public String getPassword() {
		return member.passwordHash();
	}

	@Override
	public String getUsername() {
		return member.email();
	}
}
