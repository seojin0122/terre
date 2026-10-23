package kr.terre.domain.site.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.Optional;
import kr.terre.domain.site.model.ActorLookup;
import kr.terre.domain.site.model.SiteActor;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

class CorpPermissionAspectTest {

	// 테스트용 대상: @RequireCorp 가 붙은 메서드 하나와 "실행됐는가" 기록 필드를 가진다.
	static class Target {

		boolean executed = false;

		@RequireCorp
		public String run(long memberId) {
			// 실행됐다고 기록한다.
			executed = true;
			return "ok";
		}
	}

	@Test
	void 기업_담당자가_아닌_회원이_부르면_FORBIDDEN_이_나고_대상_메서드는_실행되지_않는다() {
		// 준비(Given): 회원 정보 포트를 가짜로 만든다
		ActorLookup actorLookup = mock(ActorLookup.class);
		// 준비(Given): 7번 회원은 관리자(ADMIN)라서 기업 담당자(CORP)가 아니다
		given(actorLookup.find(7L)).willReturn(Optional.of(new SiteActor(7L, "ADMIN", null, null)));
		// 준비(Given): 대상 객체를 만들고 아스펙트를 씌운 프록시(대신 불리는 대리 객체)를 얻는다
		Target target = new Target();
		AspectJProxyFactory factory = new AspectJProxyFactory(target);
		factory.addAspect(new CorpPermissionAspect(actorLookup));
		Target proxy = factory.getProxy();

		// 실행(When) + 검증(Then): 프록시로 부르면 권한 없음(FORBIDDEN) 예외가 나야 한다
		assertThatThrownBy(() -> proxy.run(7L))
				.isInstanceOf(CustomException.class)
				.extracting(e -> ((CustomException) e).getErrorCode())
				.isEqualTo(ErrorCode.FORBIDDEN);
		// 검증(Then): 거절됐으므로 실제 메서드는 실행되지 않았어야 한다
		assertThat(target.executed).isFalse();
	}
}
