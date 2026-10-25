package kr.terre.global.security.actor;

import java.util.Collection;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * 로그인 정보에 {@link Actor} 를 함께 담는 인증 토큰.
 * JwtAuthenticationToken 을 상속하므로 기존 {@code @AuthenticationPrincipal Jwt} 도 그대로 동작한다.
 */
public class ActorAuthenticationToken extends JwtAuthenticationToken {

	// 이 토큰에 담긴 요청한 사람
	private final Actor actor;

	public ActorAuthenticationToken(Jwt jwt, Collection<? extends GrantedAuthority> authorities, Actor actor) {
		// 부모에게 토큰과 권한 목록을 넘긴다.
		super(jwt, authorities);
		// 요청한 사람을 보관한다.
		this.actor = actor;
	}

	/** 담겨 있는 요청한 사람을 돌려준다. */
	public Actor actor() {
		return actor;
	}
}
