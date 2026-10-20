package kr.terre.domain.member.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import kr.terre.domain.member.model.TokenStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

@ExtendWith(MockitoExtension.class)
class AccessTokenActiveValidatorTest {

	// 허용 목록(Redis 자리)은 Mockito 가짜로 대체한다
	@Mock
	TokenStore tokenStore;

	// 검증기에 가짜 저장소를 넣어 만든다
	@InjectMocks
	AccessTokenActiveValidator validator;

	// jti 클레임이 있거나 없는 JWT 를 만든다. 클레임 하나는 있어야 만들어지므로 sub 를 넣는다
	private static Jwt jwtWithJti(String jti) {
		Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "HS256").subject("1")
				.issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
		if (jti != null) {
			builder.claim("jti", jti);
		}
		return builder.build();
	}

	@Test
	void 허용_목록에_있는_jti_면_성공한다() {
		// 준비(Given): jti-1 은 허용 목록에 있다
		given(tokenStore.isAccessActive("jti-1")).willReturn(true);

		// 실행(When): jti-1 토큰을 검증한다
		OAuth2TokenValidatorResult result = validator.validate(jwtWithJti("jti-1"));

		// 검증(Then): 허용 목록에 있으니 오류가 없어야 한다
		assertThat(result.hasErrors()).isFalse();
	}

	@Test
	void 허용_목록에_없는_jti_면_invalid_token_으로_실패한다() {
		// 준비(Given): jti-2 는 폐기되었거나 만료되어 허용 목록에 없다
		given(tokenStore.isAccessActive("jti-2")).willReturn(false);

		// 실행(When): jti-2 토큰을 검증한다
		OAuth2TokenValidatorResult result = validator.validate(jwtWithJti("jti-2"));

		// 검증(Then): 실패하고 오류 코드는 invalid_token 이어야 한다(401 로 바뀐다)
		assertThat(result.hasErrors()).isTrue();
		assertThat(result.getErrors()).extracting("errorCode").containsExactly("invalid_token");
	}

	@Test
	void jti_가_없으면_저장소를_부르지_않고_실패한다() {
		// 실행(When): jti 클레임이 없는 토큰을 검증한다
		OAuth2TokenValidatorResult result = validator.validate(jwtWithJti(null));

		// 검증(Then): 허용 목록에 넣은 적 없는 토큰이므로 실패해야 한다
		assertThat(result.hasErrors()).isTrue();
		// 검증(Then): 조회할 키가 없으니 저장소는 불리면 안 된다
		verifyNoInteractions(tokenStore);
	}
}
