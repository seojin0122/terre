package kr.terre.domain.member.infrastructure;

import kr.terre.domain.member.model.TokenStore;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/** 서명이 맞아도 Redis 허용 목록에 없는(폐기·만료) 액세스 토큰은 거절하는 검증기. */
@Component
@RequiredArgsConstructor
class AccessTokenActiveValidator implements OAuth2TokenValidator<Jwt> {

	private final TokenStore tokenStore;

	@Override
	public OAuth2TokenValidatorResult validate(Jwt jwt) {
		// 1) 토큰 번호(jti)를 꺼낸다. 로그인 때 발급한 토큰에는 항상 있고, 없으면 null 이다.
		String jti = jwt.getId();
		// 2) jti 가 있고 허용 목록에도 있으면(예: "jti-1" 이 저장돼 있음) 통과시킨다. null 이면 목록을 조회하지 않는다.
		if (jti != null && tokenStore.isAccessActive(jti)) {
			// 3) 오류가 없는 성공 결과를 돌려준다.
			return OAuth2TokenValidatorResult.success();
		}
		// 4) jti 가 없거나 목록에 없으면(폐기·만료) 실패로 돌려준다. 코드 invalid_token 은 401 로 바뀐다.
		return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "폐기되었거나 만료된 토큰입니다.", null));
	}
}
