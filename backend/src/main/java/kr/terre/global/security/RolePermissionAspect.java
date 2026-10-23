package kr.terre.global.security;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

/** 역할 어노테이션이 붙은 메서드를 부르기 전에 현재 로그인 정보의 권한을 확인하는 아스펙트. */
@Aspect
@Component
public class RolePermissionAspect {

	// @RequireRole 이 붙은 메서드를 감싸고, 붙은 어노테이션 값을 requireRole 로 받는다.
	@Around("@annotation(requireRole)")
	public Object checkRole(ProceedingJoinPoint joinPoint, RequireRole requireRole) throws Throwable {
		// 뼈대: 권한 확인 없이 그대로 실행한다(GREEN 에서 구현).
		return joinPoint.proceed();
	}
}
