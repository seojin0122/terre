package kr.terre.global.security.config;

import java.util.List;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import kr.terre.global.security.actor.CurrentActorArgumentResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 스프링 MVC 에 {@link CurrentActorArgumentResolver} 를 등록하는 설정. */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

	// 컨트롤러 인자에 로그인 회원(Actor)을 채워 주는 변환기. 스프링이 주입해 준다.
	private final CurrentActorArgumentResolver currentActorArgumentResolver;

	@Override
	public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
		// 1) 변환기 목록에 우리 변환기를 추가한다. 이후 @CurrentActor Actor 인자에 로그인 회원이 들어간다.
		resolvers.add(currentActorArgumentResolver);
	}
}
