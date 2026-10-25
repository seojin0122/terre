package kr.terre.global.security.permission;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 소속 기업이 있는 회원만 부를 수 있는 메서드에 붙인다. 소속 기업이 없으면 FORBIDDEN 으로 막는다. */
// 메서드에만 붙일 수 있다.
@Target(ElementType.METHOD)
// 실행 중에도 남아 있어야 아스펙트(끼워 넣는 공통 처리)가 읽을 수 있다.
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireOrg {
}
