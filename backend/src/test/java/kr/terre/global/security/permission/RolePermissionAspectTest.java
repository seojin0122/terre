package kr.terre.global.security.permission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class RolePermissionAspectTest {

	// 테스트가 끝날 때마다 로그인 정보를 비워 다른 테스트에 영향을 주지 않게 한다.
	@AfterEach
	void clearContext() {
		// 현재 스레드의 로그인 정보를 지운다.
		SecurityContextHolder.clearContext();
	}

	@Test
	void CORP_권한이_없으면_FORBIDDEN_이고_대상_메서드는_실행되지_않는다() {
		// 준비(Given): ROLE_ADMIN 만 가진 로그인 사용자를 현재 로그인 정보로 넣는다.
		SecurityContextHolder.getContext()
				.setAuthentication(new TestingAuthenticationToken("7", null, "ROLE_ADMIN"));
		// 준비(Given): 실행 여부를 기록하는 대상 객체를 만든다(처음엔 called = false).
		Target target = new Target();
		// 준비(Given): 대상 객체에 아스펙트를 씌울 공장을 만든다.
		AspectJProxyFactory factory = new AspectJProxyFactory(target);
		// 준비(Given): 공장에 검사할 아스펙트를 등록한다.
		factory.addAspect(new RolePermissionAspect());
		// 준비(Given): 아스펙트가 씌워진 대상(프록시)을 얻는다. 이걸 부르면 아스펙트가 먼저 끼어든다.
		Target proxy = factory.getProxy();

		// 실행(When): CORP 전용 메서드를 부르고, 나온 예외를 잡는다(예외가 없으면 null).
		CustomException thrown = null;
		try {
			// 권한이 없으므로 여기서 예외가 나야 한다.
			proxy.run();
			// 여기까지 왔다면 막지 못한 것이므로 실패시킨다.
			fail("CORP 권한이 없는데 예외가 나지 않았다");
		} catch (CustomException e) {
			// 던져진 예외를 보관한다.
			thrown = e;
		}

		// 검증(Then): 오류 코드는 FORBIDDEN 이어야 한다(권한 없음).
		assertThat(thrown.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
		// 검증(Then): 막혔으므로 대상 메서드 본문은 실행되지 않아야 한다.
		assertThat(target.called).isFalse();
	}

	@Test
	void CONSULTANT_권한이_있으면_CONSULTANT_전용_메서드가_실행되고_결과가_돌아온다() {
		// 준비(Given): ROLE_CONSULTANT 를 가진 로그인 사용자를 현재 로그인 정보로 넣는다.
		SecurityContextHolder.getContext()
				.setAuthentication(new TestingAuthenticationToken("7", null, "ROLE_CONSULTANT"));
		// 준비(Given): 아스펙트가 씌워진 대상(프록시)을 만든다.
		Target proxy = proxyOf(new Target());

		// 실행(When): CONSULTANT 전용 메서드를 부른다.
		String result = proxy.consultantOnly();

		// 검증(Then): 권한이 맞으므로 막히지 않고 본문의 반환값 "ok" 가 돌아와야 한다.
		assertThat(result).isEqualTo("ok");
	}

	@Test
	void ADMIN_권한이_있으면_ADMIN_전용_메서드가_실행되고_결과가_돌아온다() {
		// 준비(Given): ROLE_ADMIN 을 가진 로그인 사용자를 현재 로그인 정보로 넣는다.
		SecurityContextHolder.getContext()
				.setAuthentication(new TestingAuthenticationToken("7", null, "ROLE_ADMIN"));
		// 준비(Given): 아스펙트가 씌워진 대상(프록시)을 만든다.
		Target proxy = proxyOf(new Target());

		// 실행(When): ADMIN 전용 메서드를 부른다.
		String result = proxy.adminOnly();

		// 검증(Then): 권한이 맞으므로 본문의 반환값 "ok" 가 돌아와야 한다.
		assertThat(result).isEqualTo("ok");
	}

	@Test
	void 여러_역할_중_하나만_가져도_통과한다() {
		// 준비(Given): CORP 는 없고 ROLE_CONSULTANT 만 가진 사용자를 로그인 정보로 넣는다.
		SecurityContextHolder.getContext()
				.setAuthentication(new TestingAuthenticationToken("7", null, "ROLE_CONSULTANT"));
		// 준비(Given): 아스펙트가 씌워진 대상(프록시)을 만든다.
		Target proxy = proxyOf(new Target());

		// 실행(When): {CORP, CONSULTANT} 를 허용하는 메서드를 부른다.
		String result = proxy.corpOrConsultant();

		// 검증(Then): 허용 목록 중 CONSULTANT 가 맞으므로 "ok" 가 돌아와야 한다.
		assertThat(result).isEqualTo("ok");
	}

	@Test
	void 로그인_정보가_없으면_FORBIDDEN_이다() {
		// 준비(Given): 로그인 정보를 넣지 않는다(getAuthentication() 이 null).
		// 준비(Given): 아스펙트가 씌워진 대상(프록시)을 만든다.
		Target proxy = proxyOf(new Target());

		// 실행(When) + 검증(Then): 로그인 정보가 없으므로 CustomException(FORBIDDEN) 이 나야 한다.
		assertThatThrownBy(proxy::run)
				.isInstanceOfSatisfying(CustomException.class,
						e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
	}

	// 대상 객체에 아스펙트를 씌운 프록시를 만들어 주는 도우미.
	private Target proxyOf(Target target) {
		// 공장을 만들고 대상을 넣는다.
		AspectJProxyFactory factory = new AspectJProxyFactory(target);
		// 권한 검사 아스펙트를 등록한다.
		factory.addAspect(new RolePermissionAspect());
		// 아스펙트가 씌워진 프록시를 돌려준다.
		return factory.getProxy();
	}

	/** 테스트용 대상: @RequireRole(CORP) 가 붙은 메서드와 실행 여부 기록 필드. */
	public static class Target {

		// 메서드가 실제로 실행됐는지 기록한다.
		boolean called = false;

		@RequireRole(MemberRole.CORP)
		public String run() {
			// 실행되면 기록을 남긴다.
			called = true;
			// 실행됐다는 뜻의 값을 돌려준다.
			return "ok";
		}

		@RequireRole(MemberRole.CONSULTANT)
		public String consultantOnly() {
			// 통과했다는 뜻의 값을 돌려준다.
			return "ok";
		}

		@RequireRole(MemberRole.ADMIN)
		public String adminOnly() {
			// 통과했다는 뜻의 값을 돌려준다.
			return "ok";
		}

		@RequireRole({MemberRole.CORP, MemberRole.CONSULTANT})
		public String corpOrConsultant() {
			// 통과했다는 뜻의 값을 돌려준다.
			return "ok";
		}
	}
}
