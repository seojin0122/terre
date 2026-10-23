package kr.terre.global.security.token;

/** 로그인 토큰(JWT) 발급 포트. 서명 구현은 따로 둔다. */
public interface AccessTokenIssuer {

	/** 회원 번호(sub)와 역할을 담은 토큰을 만들고, 토큰 문자열·번호(jti)·유효 시간을 돌려준다. */
	IssuedAccessToken issue(long memberId, String role);
}
