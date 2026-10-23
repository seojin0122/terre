package kr.terre.global.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kr.terre.domain.member.model.MemberRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

class CurrentActorArgumentResolverTest {

	// 테스트가 끝날 때마다 로그인 정보를 비워 다른 테스트에 영향을 주지 않게 한다.
	@AfterEach
	void clearContext() {
		// 현재 스레드의 로그인 정보를 지운다.
		SecurityContextHolder.clearContext();
	}

	@Test
	void 로그인_정보에_담긴_Actor_를_그대로_돌려준다() throws Exception {
		// 준비(Given): 로그인한 회원 정보. 회원 번호 7, 역할 CORP, 소속 기업 번호 3.
		Actor actor = new Actor(7L, MemberRole.CORP, 3L);
		// 준비(Given): 테스트용 가짜 JWT(로그인 토큰)를 만든다. 주체(subject)는 회원 번호 "7".
		Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("7").build();
		// 준비(Given): JWT 와 Actor 를 함께 담은 인증 토큰을 현재 로그인 정보로 넣는다.
		SecurityContextHolder.getContext()
				.setAuthentication(new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CORP")), actor));
		// 준비(Given): 테스트할 인자 변환기를 만든다.
		CurrentActorArgumentResolver resolver = new CurrentActorArgumentResolver();

		// 실행(When): 인자 변환을 요청한다. 파라미터·요청 정보는 쓰지 않으므로 모두 null 이다.
		Object resolved = resolver.resolveArgument(null, null, null, null);

		// 검증(Then): 로그인 정보에 담아 둔 Actor 와 같은 값이 돌아와야 컨트롤러가 그 회원으로 일한다.
		assertThat(resolved).isEqualTo(actor);
	}
}
