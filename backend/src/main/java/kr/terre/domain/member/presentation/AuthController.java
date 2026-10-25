package kr.terre.domain.member.presentation;

import jakarta.validation.Valid;
import java.time.Duration;
import kr.terre.TerreProperties;
import kr.terre.domain.member.application.LoginService;
import kr.terre.domain.member.application.LoginSession;
import kr.terre.domain.member.application.LoginSessionService;
import kr.terre.domain.member.application.MeService;
import kr.terre.domain.member.application.SignupRequest;
import kr.terre.domain.member.application.SignupResult;
import kr.terre.domain.member.application.SignupService;
import kr.terre.domain.member.model.Member;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.exception.ErrorResponse;
import kr.terre.global.security.config.SecurityConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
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
	private final SignupService signupService;
	private final TerreProperties props;
	// 액세스 토큰 디코더(서명·만료·허용 목록 검증). 로그아웃에서 회원 상태와 상관없이 제출된 토큰의 jti 를 얻을 때 쓴다.
	private final JwtDecoder accessJwtDecoder;

	/** 가입. 로그인 없이 호출하며, 성공하면 바로 로그인된 상태가 되도록 쿠키 두 개와 함께 201 과 내 정보를 돌려준다. */
	@PostMapping("/signup")
	public ResponseEntity<MeResponse> signup(@Valid @RequestBody SignupRequest request) {
		// 0) @Valid 가 SignupRequest 의 검증 규칙을 먼저 확인한다. 어기면 이 메서드는 실행되지 않고
		//    MethodArgumentNotValidException 이 나가 GlobalExceptionHandler 가 400 INVALID_REQUEST 로 바꾼다.
		// 1) 회원을 만들고 같은 트랜잭션 안에서 새 세션(액세스 토큰 + 리프레시 원문)까지 시작한다.
		//    이메일이 이미 있거나 세션 저장이 실패하면 여기서 예외가 나가고(가입도 취소됨) 아래 줄은 실행되지 않는다.
		SignupResult result = signupService.signup(request);
		Member member = result.member();
		// 2) 쿠키로 내려줄 세션을 꺼낸다.
		LoginSession session = result.session();
		// 3) 방금 만든 회원의 내 정보(프로필)를 만든다.
		MeResponse body = MeResponse.from(meService.profileOf(member));
		// 4) 201 Created 에 로그인과 같은 쿠키 두 개(Set-Cookie)를 붙이고 본문을 담아 돌려준다.
		return ResponseEntity.status(HttpStatus.CREATED).headers(sessionCookies(session)).body(body);
	}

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
			@CookieValue(name = SecurityConfig.TOKEN_COOKIE, required = false) String accessToken,
			@CookieValue(name = SecurityConfig.REFRESH_COOKIE, required = false) String refreshToken) {
		// 1) 로그인된 요청이면 토큰 번호(jti)를 꺼낸다. 인증이 없으면 jwt 가 null 이라 jti 도 null 이다.
		String jti = jwt == null ? null : jwt.getId();
		// 1-1) 인증이 없어도 액세스 쿠키가 있으면 토큰만 따로 검증해 jti 를 얻는다.
		//      회원이 정지·삭제돼 인증 변환기가 거절한 경우에도(로그아웃 경로는 401 대신 인증 없음으로 처리됨)
		//      제출된 유효한 액세스를 서버에서 폐기해야, 회원이 다시 활성화돼도 만료 전 옛 쿠키를 쓸 수 없다.
		if (jti == null) {
			jti = verifiedJti(accessToken);
		}
		// 2) 서비스에 폐기를 맡긴다. null 인 값은 서비스가 건너뛴다.
		loginSessionService.logout(jti, refreshToken);
		// 3) 본문 없는 204 에 쿠키 삭제 두 개를 붙여 돌려준다.
		return ResponseEntity.noContent().headers(clearedCookies()).build();
	}

	/**
	 * 액세스 토큰 원문을 디코더(서명·만료·허용 목록 검증)로만 확인해 jti 를 돌려준다. 회원 상태는 보지 않는다.
	 * 값이 없거나 검증에 실패하면(위조·만료·이미 폐기) 폐기할 것이 없으므로 null 을 돌려준다.
	 */
	private String verifiedJti(String accessToken) {
		// 1) 쿠키가 없거나 빈 값이면 폐기할 액세스가 없다.
		if (accessToken == null || accessToken.isEmpty()) {
			return null;
		}
		try {
			// 2) 서명이 맞고 만료·폐기되지 않은 토큰만 해석된다. 그 토큰의 jti 를 꺼낸다.
			return accessJwtDecoder.decode(accessToken).getId();
		} catch (JwtException e) {
			// 3) 해석 실패(위조·만료·이미 폐기)면 서버에 남은 것이 없으니 건너뛴다.
			return null;
		}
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
