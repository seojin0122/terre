package kr.terre.domain.member.infrastructure;

import kr.terre.domain.member.model.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;

/** 이메일로 회원을 찾아 Spring Security 가 비밀번호를 비교할 수 있게 넘긴다. 변환만 하고 규칙은 두지 않는다. */
@Component
@RequiredArgsConstructor
public class MemberUserDetailsService implements UserDetailsService {

	private final MemberRepository memberRepository;

	@Override
	public UserDetails loadUserByUsername(String email) {
		return memberRepository.findByEmail(email)
				.map(MemberPrincipal::new)
				.orElseThrow(() -> new UsernameNotFoundException("회원을 찾을 수 없어요."));
	}
}
