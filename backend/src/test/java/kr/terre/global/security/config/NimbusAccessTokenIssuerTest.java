package kr.terre.global.security.config;

import java.time.Duration;
import java.time.Instant;
import kr.terre.TerreProperties;
import kr.terre.global.security.config.SecurityConfig;
import kr.terre.global.security.token.IssuedAccessToken;
import kr.terre.global.security.token.NimbusAccessTokenIssuer;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


/** 발급한 토큰을 SecurityConfig 의 실제 디코더로 검증해, 발급과 검증이 서로 맞는지 확인한다. */
class NimbusAccessTokenIssuerTest {

	// 토큰에 서명할 때 쓰는 비밀키(테스트용 가짜 값, HS256 은 32글자 이상 필요)
	private static final String SECRET = "test-secret-test-secret-test-secret-0123456789";
	// SECRET 과 다른 비밀키. 위조 토큰 거부를 확인할 때만 쓴다
	private static final String OTHER_SECRET = "other-secret-other-secret-other-secret-9876543210";
	// 액세스 토큰 유효 시간(분 단위). 운영의 accessTtlMinutes 설정과 같은 역할이다
	private static final int TTL_MINUTES = 7;
	// 리프레시 토큰 유효 기간(일). 이 테스트에서는 쓰지 않지만 설정 객체 생성에 필요하다
	private static final int REFRESH_DAYS = 14;

	private static TerreProperties props(String secret) {
		// 1) 설정 객체를 만든다. 비밀키와 액세스 유효 시간만 의미 있고 나머지(false, null)는 이 테스트에서 쓰지 않는다
		return new TerreProperties(secret, TTL_MINUTES, REFRESH_DAYS, false, null, null, null, null, null, null);
	}

	// SecurityConfig 와 같은 패키지라 빈 메서드로 운영과 같은 디코더를 만든다.
	// JwtDecoder = 토큰 문자열을 받아 서명·만료를 검사하고, 통과하면 안의 내용(Jwt)을 꺼내 주는 도구
	private static JwtDecoder decoder(String secret) {
		// 1) 운영 코드와 같은 방식으로 만든 디코더를 돌려준다. secret 이 다르면 서명 검사 결과도 달라진다
		return new SecurityConfig().jwtDecoder(props(secret));
	}

	// 테스트 대상: SECRET 으로 서명하는 발급기
	private final NimbusAccessTokenIssuer issuer = new NimbusAccessTokenIssuer(props(SECRET));

	@Test
	void 발급한_토큰은_검증되고_회원번호와_역할을_담는다() {
		// 준비(Given): 아래에서 쓸 값은 회원번호 42 와 역할 "ADMIN" 이다. 별도 준비 코드는 없다

		// 실행(When): 회원번호 42, 역할 ADMIN 으로 발급한다. issued.value() 에 "xxxxx.yyyyy.zzzzz" 모양의 토큰 문자열이 담긴다
		IssuedAccessToken issued = issuer.issue(42L, "ADMIN");

		// 실행(When): 같은 비밀키의 디코더로 토큰을 풀어 본다. 서명·만료가 맞으면 내용(Jwt)이 jwt 에 담긴다
		Jwt jwt = decoder(SECRET).decode(issued.value());

		// 검증(Then): subject(토큰 주인을 가리키는 칸)가 문자열 "42" 여야 한다.
		// MeController 가 subject 를 Long.parseLong 으로 숫자로 바꾸므로 문자열 숫자여야 한다
		assertThat(jwt.getSubject()).isEqualTo("42");
		// 검증(Then): role 클레임(토큰에 담긴 이름 붙은 값)이 "ADMIN" 이어야 한다. 권한 판단에 쓰이기 때문이다
		assertThat(jwt.<String>getClaim("role")).isEqualTo("ADMIN");
	}

	@Test
	void 만료_시각은_발급_시각에서_액세스_유효시간만큼_뒤다() {
		// 실행(When): 회원번호 1, 역할 USER 로 발급한 토큰을 같은 비밀키로 풀어 jwt 에 담는다
		Jwt jwt = decoder(SECRET).decode(issuer.issue(1L, "USER").value());

		// 검증(Then): iat(issuedAt, 발급 시각)이 비어 있지 않아야 한다. 비어 있으면 아래 계산이 불가능하다
		assertThat(jwt.getIssuedAt()).isNotNull();
		// 검증(Then): exp(expiresAt, 만료 시각) - iat 가 정확히 설정한 분(7분)이어야 한다.
		// 쿠키 Max-Age 와 같은 accessTtlMinutes 를 따라야 토큰이 쿠키보다 먼저/늦게 죽지 않는다
		assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()))
				.isEqualTo(Duration.ofMinutes(TTL_MINUTES));
		// 검증(Then): 발급 시각이 지금 기준 앞뒤 10초 안이어야 한다. 엉뚱한 과거·미래 시각을 넣지 않았는지 보는 것이다
		assertThat(jwt.getIssuedAt()).isBetween(Instant.now().minusSeconds(10), Instant.now().plusSeconds(10));
	}

	@Test
	void 다른_비밀키로_서명을_검증하면_실패한다() {
		// 준비(Given): SECRET 으로 서명한 토큰을 발급한다. token 은 SECRET 을 아는 쪽만 통과시킬 수 있다
		String token = issuer.issue(1L, "USER").value();

		// 실행(When) + 검증(Then): OTHER_SECRET 디코더로 풀면 서명이 맞지 않아 JwtException(토큰 검증 실패 예외)이 나야 한다.
		// 이게 통과해 버리면 서명 검증이 안 되는 것이므로, 위조 토큰을 거부하는지 확인하는 줄이다
		assertThatThrownBy(() -> decoder(OTHER_SECRET).decode(token)).isInstanceOf(JwtException.class);
	}

	@Test
	void 토큰의_jti_클레임은_발급_결과의_jti_와_같다() {
		// 실행(When): 회원번호 1, 역할 USER 로 발급한다. issued.jti() 에 토큰 번호(UUID 문자열)가 담긴다
		IssuedAccessToken issued = issuer.issue(1L, "USER");

		// 실행(When): 토큰 문자열을 같은 비밀키로 풀어 jwt 에 담는다
		Jwt jwt = decoder(SECRET).decode(issued.value());

		// 검증(Then): 토큰 안의 jti 클레임이 비어 있지 않아야 한다. 허용목록에 올릴 번호가 토큰에 있어야 하기 때문이다
		assertThat(jwt.getId()).isNotBlank();
		// 검증(Then): 토큰 안의 jti 와 발급 결과의 jti 가 같아야 한다. 나중에 허용목록에 저장한 번호로 토큰을 찾기 때문이다
		assertThat(jwt.getId()).isEqualTo(issued.jti());
	}

	@Test
	void 두_번_발급하면_jti_가_서로_다르다() {
		// 실행(When): 같은 회원·역할로 두 번 발급한다. 각각 자기 토큰 번호를 가진다
		IssuedAccessToken first = issuer.issue(1L, "USER");
		IssuedAccessToken second = issuer.issue(1L, "USER");

		// 검증(Then): 두 jti 가 달라야 한다. 같으면 토큰 하나만 골라 무효화할 수 없다
		assertThat(first.jti()).isNotEqualTo(second.jti());
	}

	@Test
	void 발급_결과의_ttl_은_액세스_유효시간이다() {
		// 실행(When): 회원번호 1, 역할 USER 로 발급한다. issued.ttl() 에 유효 시간이 담긴다
		IssuedAccessToken issued = issuer.issue(1L, "USER");

		// 검증(Then): ttl 이 설정한 분(7분)과 같아야 한다. 허용목록 보관 시간이 토큰 수명과 어긋나지 않게 하기 위해서다
		assertThat(issued.ttl()).isEqualTo(Duration.ofMinutes(TTL_MINUTES));
	}
}
