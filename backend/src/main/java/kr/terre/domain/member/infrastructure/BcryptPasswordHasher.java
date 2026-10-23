package kr.terre.domain.member.infrastructure;

import kr.terre.domain.member.model.PasswordHasher;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** 비밀번호 해시 포트의 구현. 스프링 시큐리티의 PasswordEncoder(BCrypt)를 감싼다. */
@Component
@RequiredArgsConstructor
class BcryptPasswordHasher implements PasswordHasher {

	// SecurityConfig 에 등록된 BCrypt 인코더
	private final PasswordEncoder passwordEncoder;

	@Override
	public boolean matches(String raw, String hash) {
		// 원문과 저장된 해시가 맞는지 확인한다
		return passwordEncoder.matches(raw, hash);
	}

	@Override
	public String hash(String raw) {
		// 원문을 BCrypt 해시로 바꾼다(매번 소금이 달라 결과가 다르다)
		return passwordEncoder.encode(raw);
	}
}
