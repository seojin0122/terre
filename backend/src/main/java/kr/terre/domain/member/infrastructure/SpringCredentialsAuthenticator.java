package kr.terre.domain.member.infrastructure;

import java.util.Optional;
import kr.terre.domain.member.model.CredentialsAuthenticator;
import kr.terre.domain.member.model.Member;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;

/** CredentialsAuthenticator 포트를 Spring Security 의 AuthenticationManager 로 구현하는 어댑터. 변환만 하고 규칙은 두지 않는다. */
@Component
@RequiredArgsConstructor
public class SpringCredentialsAuthenticator implements CredentialsAuthenticator {

	private final AuthenticationManager authenticationManager;

	@Override
	public Optional<Member> authenticate(String email, String rawPassword) {
		try {
			// 없는 이메일·틀린 비밀번호는 모두 같은 결과(빈 값)로 돌려 계정 존재 여부를 숨긴다.
			var result = authenticationManager.authenticate(
					new UsernamePasswordAuthenticationToken(email, rawPassword));
			if (result.getPrincipal() instanceof MemberPrincipal principal) {
				return Optional.of(principal.member());
			}
			return Optional.empty();
		} catch (AuthenticationException e) {
			return Optional.empty();
		}
	}
}
