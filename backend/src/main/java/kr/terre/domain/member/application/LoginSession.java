package kr.terre.domain.member.application;

import kr.terre.global.security.token.IssuedAccessToken;

/**
 * 새로 발급한 로그인 세션.
 *
 * @param access       새 액세스 토큰
 * @param refreshToken 새 리프레시 토큰 원문(저장소에는 해시만 저장하고, 원문은 사용자에게만 준다)
 */
public record LoginSession(IssuedAccessToken access, String refreshToken) {
}
