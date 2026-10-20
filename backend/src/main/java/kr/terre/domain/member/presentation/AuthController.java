package kr.terre.domain.member.presentation;

import java.time.Duration;
import kr.terre.TerreProperties;
import kr.terre.domain.member.application.LoginService;
import kr.terre.domain.member.application.LoginSession;
import kr.terre.domain.member.application.LoginSessionService;
import kr.terre.domain.member.application.MeService;
import kr.terre.domain.member.model.Member;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.exception.ErrorResponse;
import kr.terre.global.security.SecurityConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

	private final LoginService loginService;
	private final LoginSessionService loginSessionService;
	private final MeService meService;
	private final TerreProperties props;

	@PostMapping("/login")
	public ResponseEntity<MeResponse> login(@RequestBody LoginRequest request) {
		// 1) 이메일·비밀번호를 확인해 회원을 얻는다. 틀리면 여기서 예외가 나가 아래 줄은 실행되지 않는다.
		Member member = loginService.login(request.email(), request.password());
		// 2) 새 세션(액세스 토큰 + 리프레시 원문)을 시작한다. 저장소 기록은 서비스가 한다.
		LoginSession session = loginSessionService.start(member);
		// 3) 응답 본문에 쓸 내 정보를 만든다.
		MeResponse body = MeResponse.from(meService.profileOf(member));
		// 4) 200 응답에 쿠키 두 개를 붙이고 본문을 담아 돌려준다.
		return ResponseEntity.ok().headers(sessionCookies(session)).body(body);
	}

	/** 리프레시 쿠키로 새 쿠키 두 개를 받는다. 성공하면 본문 없이 204. */
	@PostMapping("/refresh")
	public ResponseEntity<?> refresh(
			@CookieValue(name = SecurityConfig.REFRESH_COOKIE, required = false) String refreshToken) {
		// 1) 쿠키가 없거나 빈 값(예: null, "")이면 서비스를 부르지 않고 바로 예외를 던진다. 전역 핸들러가 401 + code 본문으로 바꾼다.
		if (refreshToken == null || refreshToken.isEmpty()) {
			throw new CustomException(ErrorCode.INVALID_REFRESH_TOKEN);
		}
		try {
			// 2) 옛 리프레시를 새 세션(새 액세스 + 새 리프레시)으로 바꾼다. 모르는·재사용된 값이면 예외가 나 3)으로 간다.
			LoginSession session = loginSessionService.refresh(refreshToken);
			// 3) 새 쿠키 두 개를 붙여 본문 없는 204 로 돌려준다.
			return ResponseEntity.noContent().headers(sessionCookies(session)).build();
		} catch (CustomException e) {
			// 4) 리프레시가 잘못된 경우가 아니면 쿠키를 건드리지 않고 그대로 다시 던진다(전역 핸들러가 처리).
			if (e.getErrorCode() != ErrorCode.INVALID_REFRESH_TOKEN) {
				throw e;
			}
			// 5) 잘못된 리프레시면 전역 핸들러와 같은 모양({message, code}) 본문을 직접 만들고, 두 쿠키를 지우는 Set-Cookie 를 붙인다.
			ErrorCode errorCode = e.getErrorCode();
			return ResponseEntity.status(errorCode.getStatus())
					.headers(clearedCookies())
					.body(ErrorResponse.of(errorCode, e.getMessage()));
		}
	}

	/** 세션을 쿠키 두 개(액세스, 리프레시)의 Set-Cookie 헤더로 바꾼다. 로그인과 리프레시가 같이 쓴다. */
	private HttpHeaders sessionCookies(LoginSession session) {
		// 1) 액세스 쿠키(HttpOnly, Lax, 전체 경로). 수명은 토큰 유효시간과 같다(예: 30분 = 1800초).
		ResponseCookie accessCookie = cookie(SecurityConfig.TOKEN_COOKIE, session.access().value(), "Lax", "/",
				session.access().ttl());
		// 2) 리프레시 쿠키(HttpOnly, Strict, /api/v1/auth 경로만). 수명은 설정 일수(예: 14일 = 1209600초).
		ResponseCookie refreshCookie = cookie(SecurityConfig.REFRESH_COOKIE, session.refreshToken(), "Strict",
				"/api/v1/auth", Duration.ofDays(props.refreshTtlDays()));
		// 3) 빈 헤더 묶음을 만든다.
		HttpHeaders headers = new HttpHeaders();
		// 4) Set-Cookie 를 두 번 더한다(같은 이름의 헤더가 두 줄로 나간다).
		headers.add(HttpHeaders.SET_COOKIE, accessCookie.toString());
		headers.add(HttpHeaders.SET_COOKIE, refreshCookie.toString());
		// 5) 쿠키 두 개가 담긴 헤더 묶음을 돌려준다.
		return headers;
	}

	/** 로그아웃. 로그인 안 한 상태여도 204 로 답한다(permitAll). 서버 쪽 토큰을 폐기하고 쿠키 두 개를 지운다. */
	@PostMapping("/logout")
	public ResponseEntity<Void> logout(
			@AuthenticationPrincipal Jwt jwt,
			@CookieValue(name = SecurityConfig.REFRESH_COOKIE, required = false) String refreshToken) {
		// 1) 로그인된 요청이면 토큰 번호(jti)를 꺼낸다. 인증이 없으면 jwt 가 null 이라 jti 도 null 이다.
		String jti = jwt == null ? null : jwt.getId();
		// 2) 서비스에 폐기를 맡긴다. null 인 값은 서비스가 건너뛴다.
		loginSessionService.logout(jti, refreshToken);
		// 3) 본문 없는 204 에 쿠키 삭제 두 개를 붙여 돌려준다.
		return ResponseEntity.noContent().headers(clearedCookies()).build();
	}

	/** 두 쿠키를 지우는 Set-Cookie 헤더(Max-Age=0). 만들 때와 같은 Path 여야 브라우저가 지운다. */
	private HttpHeaders clearedCookies() {
		// 1) 빈 헤더 묶음을 만든다.
		HttpHeaders headers = new HttpHeaders();
		// 2) 액세스 쿠키 삭제(Path=/).
		headers.add(HttpHeaders.SET_COOKIE, tokenCookie("", Duration.ZERO).toString());
		// 3) 리프레시 쿠키 삭제(Path=/api/v1/auth).
		headers.add(HttpHeaders.SET_COOKIE,
				cookie(SecurityConfig.REFRESH_COOKIE, "", "Strict", "/api/v1/auth", Duration.ZERO).toString());
		// 4) 쿠키 삭제 두 개가 담긴 묶음을 돌려준다.
		return headers;
	}

	private ResponseCookie tokenCookie(String value, Duration maxAge) {
		return cookie(SecurityConfig.TOKEN_COOKIE, value, "Lax", "/", maxAge);
	}

	/** 쿠키 한 개를 만든다. 자바스크립트가 못 읽게(HttpOnly) 하고, https 여부(secure)는 설정을 따른다. */
	private ResponseCookie cookie(String name, String value, String sameSite, String path, Duration maxAge) {
		return ResponseCookie.from(name, value)
				.httpOnly(true)
				.secure(props.cookieSecure())
				.sameSite(sameSite)
				.path(path)
				.maxAge(maxAge)
				.build();
	}
}
