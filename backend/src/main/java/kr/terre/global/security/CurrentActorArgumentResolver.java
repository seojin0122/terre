package kr.terre.global.security;

import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** {@link CurrentActor} 가 붙은 컨트롤러 인자에 로그인한 회원({@link Actor})을 채워 준다. */
@Component
public class CurrentActorArgumentResolver implements HandlerMethodArgumentResolver {

	@Override
	public boolean supportsParameter(MethodParameter parameter) {
		// 뼈대: 구현은 GREEN 에서 한다.
		throw new UnsupportedOperationException();
	}

	@Override
	public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
			NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
		// 1) 현재 스레드에 저장된 로그인 정보를 꺼낸다. 로그인 전이면 null 이 돌아온다.
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		// 2) Actor 를 담은 토큰이면 그 안의 Actor 를 그대로 돌려준다. (예: 회원 7번 CORP -> Actor(7, CORP, 3))
		if (authentication instanceof ActorAuthenticationToken token) {
			return token.actor();
		}
		// 3) 로그인 정보가 없거나 다른 방식의 인증이면 요청한 사람을 알 수 없으므로 FORBIDDEN 예외를 던진다.
		//    (UNAUTHORIZED 코드가 아직 없어 기존 FORBIDDEN 을 쓴다)
		throw new CustomException(ErrorCode.FORBIDDEN);
	}
}
