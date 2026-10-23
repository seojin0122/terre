package kr.terre.global.security.permission;

import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** 소속 기업 어노테이션이 붙은 메서드를 부르기 전에 로그인한 회원에게 소속 기업이 있는지 확인하는 아스펙트. */
@Aspect
@Component
public class OrgPermissionAspect {

	// @RequireOrg 가 붙은 메서드를 감싼다.
	@Around("@annotation(kr.terre.global.security.permission.RequireOrg)")
	public Object checkOrg(ProceedingJoinPoint joinPoint) throws Throwable {
		// 1) 현재 스레드의 로그인 정보를 꺼낸다. 로그인하지 않았으면 null 이다.
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

		// 2) 로그인 정보에 회원 정보(Actor)가 담겨 있지 않으면 FORBIDDEN 으로 막는다(대상 메서드는 실행 안 함).
		if (!(authentication instanceof ActorAuthenticationToken token)) {
			throw new CustomException(ErrorCode.FORBIDDEN);
		}

		// 3) 소속 기업 번호가 없으면 FORBIDDEN 으로 막는다(대상 메서드는 실행 안 함).
		if (token.actor().orgId() == null) {
			throw new CustomException(ErrorCode.FORBIDDEN);
		}

		// 4) 소속 기업이 있으면 대상 메서드를 실행하고 그 결과를 돌려준다.
		return joinPoint.proceed();
	}
}
