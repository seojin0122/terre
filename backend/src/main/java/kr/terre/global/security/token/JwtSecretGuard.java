package kr.terre.global.security.token;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import kr.terre.TerreProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * 로그인 토큰 서명 비밀값(terre.jwt-secret)을 서버가 시작될 때 검사한다.
 * 잘못된 비밀값으로 떠 있다가 로그인할 때서야 500 이 나는 것보다, 시작을 막아 바로 알아채게 한다.
 */
@Component
@RequiredArgsConstructor
class JwtSecretGuard {

	/** HS256 서명에 필요한 최소 길이(바이트). */
	private static final int MIN_SECRET_BYTES = 32;

	/** application.yml 의 개발용 기본값. 운영에서는 쓰면 안 된다. */
	private static final String DEV_DEFAULT_SECRET = "dev-only-secret-change-me-dev-only-secret-change-me";

	private final TerreProperties props;
	private final Environment environment;

	@PostConstruct
	void validate() {
		// 1) 설정에서 비밀값을 읽는다. 아직 아무것도 검사하지 않았다
		String secret = props.jwtSecret();

		// 2) 비어 있거나 32바이트보다 짧으면 시작하지 않는다. 비밀값 자체는 메시지에 넣지 않는다
		if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
			throw new IllegalStateException(
					"terre.jwt-secret(JWT_SECRET)이 비어 있거나 너무 짧습니다. " + MIN_SECRET_BYTES + "바이트 이상의 무작위 값이 필요합니다.");
		}

		// 3) 운영(APP_ENV=production)에서 개발용 기본값을 그대로 쓰고 있으면 시작하지 않는다
		boolean production = "production".equals(environment.getProperty("APP_ENV", "development"));
		if (production && DEV_DEFAULT_SECRET.equals(secret)) {
			throw new IllegalStateException("운영(APP_ENV=production)에서는 개발용 기본 JWT 비밀값을 쓸 수 없습니다. JWT_SECRET 을 설정해 주세요.");
		}
	}
}
