package kr.terre.global.security.token;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import kr.terre.TerreProperties;
import kr.terre.global.security.config.SecurityConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/** Nimbus(Spring Security 제공)로 HS256 서명 토큰을 만드는 발급 구현. */
@Component
@RequiredArgsConstructor
public class NimbusAccessTokenIssuer implements AccessTokenIssuer {

	// 설정 객체. 비밀키(jwtSecret)와 유효 시간(accessTtlMinutes)을 여기서 읽는다
	private final TerreProperties props;

	@Override
	public IssuedAccessToken issue(long memberId, String role) {
		// 1) 비밀 문자열을 UTF-8 바이트로 바꿔 HmacSHA256 서명용 키를 만든다 (SecurityConfig.jwtDecoder 와 같은 방식이라 검증이 맞는다)
		SecretKey key = new SecretKeySpec(props.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");

		// 2) 서명 도구(encoder)를 만든다. ImmutableSecret 은 "바뀌지 않는 비밀키 보관함"이다
		NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));

		// 3) 지금 시각을 한 번만 읽어 발급 시각과 만료 시각이 서로 어긋나지 않게 한다
		Instant now = Instant.now();

		// 4) jti(토큰 하나하나에 붙는 고유 번호)를 새 UUID 문자열로 만든다. 발급할 때마다 값이 달라진다
		String jti = UUID.randomUUID().toString();

		// 5) 토큰 유효 시간을 설정값(분)에서 Duration 으로 만든다. 예: 30 이면 30분
		Duration ttl = Duration.ofMinutes(props.accessTtlMinutes());

		// 6) 클레임(claim, 토큰 안에 담는 정보 묶음)을 만든다: sub=회원 번호 문자열, role=역할, 발급·만료 시각, id=jti
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.subject(String.valueOf(memberId))
				.claim("role", role)
				.issuedAt(now)
				.expiresAt(now.plus(ttl))
				.id(jti)
				.build();

		// 7) 헤더(토큰 맨 앞 정보)에 서명 방식이 HS256 이라고 명시한다
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();

		// 8) 헤더와 클레임에 서명해 "xxxxx.yyyyy.zzzzz" 모양의 토큰 문자열을 얻는다
		String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

		// 9) 토큰 문자열, jti, 유효 시간을 묶어 돌려준다
		return new IssuedAccessToken(token, jti, ttl);
	}
}
