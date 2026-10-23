package kr.terre.global.security.actor;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kr.terre.domain.member.model.MemberRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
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

	// 변환기 적용 대상 판별용 샘플 메서드 모음. 인자의 모양만 다르고 몸체는 비어 있다.
	static class Samples {

		// @CurrentActor 가 붙은 Actor 인자: 변환기를 써야 한다.
		void annotated(@CurrentActor Actor actor) {
		}

		// @CurrentActor 가 없는 Actor 인자: 변환기를 쓰면 안 된다.
		void notAnnotated(Actor actor) {
		}

		// @CurrentActor 가 붙었지만 Actor 가 아닌 String 인자: 변환기를 쓰면 안 된다.
		void wrongType(@CurrentActor String name) {
		}
	}

	@Test
	void CurrentActor_가_붙은_Actor_인자에만_변환기를_쓴다() throws Exception {
		// 준비(Given): 테스트할 인자 변환기를 만든다.
		CurrentActorArgumentResolver resolver = new CurrentActorArgumentResolver();
		// 준비(Given): annotated 메서드의 첫 번째(0번) 인자 정보를 만든다.
		MethodParameter annotated = new MethodParameter(Samples.class.getDeclaredMethod("annotated", Actor.class), 0);
		// 준비(Given): notAnnotated 메서드의 첫 번째 인자 정보를 만든다.
		MethodParameter notAnnotated = new MethodParameter(Samples.class.getDeclaredMethod("notAnnotated", Actor.class), 0);
		// 준비(Given): wrongType 메서드의 첫 번째 인자 정보를 만든다.
		MethodParameter wrongType = new MethodParameter(Samples.class.getDeclaredMethod("wrongType", String.class), 0);

		// 실행(When): 세 인자에 대해 변환기 적용 여부를 각각 묻는다.
		boolean forAnnotated = resolver.supportsParameter(annotated);
		// 실행(When): @CurrentActor 가 없는 Actor 인자의 결과.
		boolean forNotAnnotated = resolver.supportsParameter(notAnnotated);
		// 실행(When): Actor 가 아닌 인자의 결과.
		boolean forWrongType = resolver.supportsParameter(wrongType);

		// 검증(Then): @CurrentActor 가 붙은 Actor 인자는 true 여야 로그인 회원이 채워진다.
		assertThat(forAnnotated).isTrue();
		// 검증(Then): 표시가 없는 Actor 인자는 false 여야 다른 변환기와 충돌하지 않는다.
		assertThat(forNotAnnotated).isFalse();
		// 검증(Then): Actor 가 아닌 인자는 false 여야 엉뚱한 타입에 Actor 를 넣지 않는다.
		assertThat(forWrongType).isFalse();
	}
}
