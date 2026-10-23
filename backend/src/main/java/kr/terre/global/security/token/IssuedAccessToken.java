package kr.terre.global.security.token;

import java.time.Duration;

/**
 * 발급된 액세스 토큰 결과.
 *
 * @param value 토큰 문자열 ("xxxxx.yyyyy.zzzzz" 모양)
 * @param jti   토큰 번호(UUID 문자열). 토큰마다 달라진다
 * @param ttl   유효 시간
 */
public record IssuedAccessToken(String value, String jti, Duration ttl) {
}
