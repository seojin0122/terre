package kr.terre.domain.site.application;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 기업 담당자(CORP)만 부를 수 있는 서비스 메서드에 붙인다.
 * 붙이는 메서드의 첫 번째 인자는 반드시 {@code long memberId} 여야 한다(권한 확인 때 이 값으로 회원을 찾는다).
 */
// 메서드에만 붙일 수 있다.
@Target(ElementType.METHOD)
// 실행 중에도 남아 있어야 아스펙트가 찾을 수 있다.
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireCorp {
}
