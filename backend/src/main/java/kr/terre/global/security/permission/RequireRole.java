package kr.terre.global.security.permission;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import kr.terre.global.security.actor.MemberRole;

/** 값에 적은 역할 중 하나라도 가진 로그인 사용자만 부를 수 있는 메서드에 붙인다. 예: @RequireRole({CORP, CONSULTANT}) */
// 메서드에만 붙일 수 있다.
@Target(ElementType.METHOD)
// 실행 중에도 남아 있어야 아스펙트(끼워 넣는 공통 처리)가 읽을 수 있다.
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireRole {

	// 허용할 역할 목록. 이 중 하나만 가져도 통과한다.
	MemberRole[] value();
}
