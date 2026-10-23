package kr.terre.global.security.config;

import kr.terre.domain.member.infrastructure.MemberUserDetailsService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 이메일·비밀번호 인증 배선. SecurityConfig 와 분리해 두어,
 * 회원 저장소가 필요 없는 웹 슬라이스 테스트가 이 설정 때문에 깨지지 않게 한다.
 */
@Configuration
public class AuthenticationConfig {

	@Bean
	AuthenticationManager authenticationManager(MemberUserDetailsService userDetailsService,
			PasswordEncoder passwordEncoder) {
		DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
		provider.setPasswordEncoder(passwordEncoder);
		return new ProviderManager(provider);
	}
}
