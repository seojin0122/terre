package kr.terre.global.security.permission;

import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** 역할 어노테이션이 붙은 메서드를 부르기 전에 현재 로그인 정보의 권한을 확인하는 아스펙트. */
@Aspect
@Component
public class RolePermissionAspect {

	// @RequireRole 이 붙은 메서드를 감싸고, 붙은 어노테이션 값을 requireRole 로 받는다.
	@Around("@annotation(requireRole)")
	public Object checkRole(ProceedingJoinPoint joinPoint, RequireRole requireRole) throws Throwable {
		// 1) 현재 스레드의 로그인 정보를 꺼낸다. 로그인하지 않았으면 null 이다.
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

		// 2) 로그인 정보가 없거나 인증되지 않았으면 FORBIDDEN 으로 막는다(대상 메서드는 실행 안 함).
		if (authentication == null || !authentication.isAuthenticated()) {
			throw new CustomException(ErrorCode.FORBIDDEN);
		}

		// 3) 허용 역할을 하나씩 보며 로그인 사용자가 "ROLE_" + 역할 이름 권한을 가졌는지 확인한다. 예: CORP -> "ROLE_CORP"
		for (MemberRole role : requireRole.value()) {
			// 4) 사용자의 권한 목록 중 같은 이름이 있는지 찾는다.
			for (GrantedAuthority authority : authentication.getAuthorities()) {
				// 5) 하나라도 맞으면 통과: 대상 메서드를 실행하고 그 결과를 돌려준다.
				if (("ROLE_" + role.name()).equals(authority.getAuthority())) {
					return joinPoint.proceed();
				}
			}
		}

		// 6) 맞는 권한이 하나도 없으면 FORBIDDEN 으로 막는다(대상 메서드는 실행 안 함).
		throw new CustomException(ErrorCode.FORBIDDEN);
	}
}
