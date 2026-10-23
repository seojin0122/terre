package kr.terre.domain.site.application;

import kr.terre.domain.site.model.ActorLookup;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

/** {@link RequireCorp} 가 붙은 메서드를 부르기 전에 기업 담당자인지 확인하는 아스펙트(끼워 넣는 공통 처리). */
@Aspect
@Component
@RequiredArgsConstructor
public class CorpPermissionAspect {

	// 회원 정보를 찾는 포트.
	private final ActorLookup actorLookup;

	// @RequireCorp 가 붙은 메서드를 감싸고, 첫 인자를 memberId 로 받는다.
	@Around("@annotation(kr.terre.domain.site.application.RequireCorp) && args(memberId, ..)")
	public Object check(ProceedingJoinPoint joinPoint, long memberId) throws Throwable {
		// 뼈대: 권한 확인 없이 그대로 실행한다(GREEN 에서 구현).
		return joinPoint.proceed();
	}
}
