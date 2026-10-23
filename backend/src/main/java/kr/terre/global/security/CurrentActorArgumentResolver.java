package kr.terre.global.security;

import org.springframework.core.MethodParameter;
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
		// 뼈대: 구현은 GREEN 에서 한다.
		throw new UnsupportedOperationException();
	}
}
