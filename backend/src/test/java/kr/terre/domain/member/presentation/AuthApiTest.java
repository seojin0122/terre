package kr.terre.domain.member.presentation;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.iterableWithSize;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Duration;
import kr.terre.TerreProperties;
import kr.terre.domain.member.application.LoginService;
import kr.terre.domain.member.application.LoginSession;
import kr.terre.domain.member.application.LoginSessionService;
import kr.terre.domain.member.application.MeService;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.domain.member.model.MyProfile;
import kr.terre.domain.member.model.OrgRef;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.IssuedAccessToken;
import kr.terre.global.security.SecurityConfig;
import kr.terre.domain.member.model.MemberRepository;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

// 로그인·로그아웃·내 정보 API 를 DB 없이 웹 계층만 띄워 확인한다.
@WebMvcTest(controllers = { AuthController.class, MeController.class })
@Import(SecurityConfig.class)
@EnableConfigurationProperties(TerreProperties.class)
@TestPropertySource(properties = {
		"terre.jwt-secret=fake-secret-fake-secret-fake-secret-0123",
		"terre.access-ttl-minutes=30",
		"terre.refresh-ttl-days=14",
		"terre.cookie-secure=false"
})
class AuthApiTest {

	private static final String LOGIN_BODY = "{\"email\":\"user@example.com\",\"password\":\"fake-pass\"}";

	@Autowired
	MockMvc mvc;

	// SecurityConfig 가 주입받는 토큰 검증기 가짜(진짜는 @Component 라 슬라이스에 안 뜬다). jwt() 요청은 검증기를 거치지 않는다
	@MockitoBean
	OAuth2TokenValidator<Jwt> accessTokenActiveValidator;
	// 변환기는 Converter 라서 슬라이스에 진짜가 뜬다. 그 진짜가 쓰는 회원 저장소 가짜(jwt() 요청은 변환기를 거치지 않는다)
	@MockitoBean
	MemberRepository memberRepository;

	@MockitoBean
	LoginService loginService;
	// 로그인 성공 시 세션(액세스 + 리프레시)을 시작하는 서비스 가짜
	@MockitoBean
	LoginSessionService loginSessionService;
	@MockitoBean
	MeService meService;

	private final Member member = new Member(7L, 10L, "user@example.com", "hash", "홍길동", MemberRole.CORP,
			MemberStatus.ACTIVE, true);
	private final MyProfile profile = new MyProfile(7L, "user@example.com", "홍길동", MemberRole.CORP,
			new OrgRef(10L, "테스트기업"), true);

	@Test
	void 로그인에_성공하면_내_정보와_액세스_리프레시_쿠키_두_개를_내려준다() throws Exception {
		// 준비(Given): 이메일·비밀번호가 맞으면 회원 7번이 나온다
		given(loginService.login("user@example.com", "fake-pass")).willReturn(member);
		// 준비(Given): 세션 시작 결과는 액세스(fake-token, 30분)와 리프레시 원문(fake-refresh)이다
		given(loginSessionService.start(member)).willReturn(new LoginSession(
				new IssuedAccessToken("fake-token", "fake-jti", Duration.ofMinutes(30)), "fake-refresh"));
		// 준비(Given): 내 정보 응답에 쓸 프로필
		given(meService.profileOf(member)).willReturn(profile);

		// 실행(When) + 검증(Then): 로그인하면 본문은 그대로이고 Set-Cookie 가 두 개여야 한다
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(7))
				.andExpect(jsonPath("$.email").value("user@example.com"))
				.andExpect(jsonPath("$.name").value("홍길동"))
				.andExpect(jsonPath("$.role").value("CORP"))
				.andExpect(jsonPath("$.org.id").value(10))
				.andExpect(jsonPath("$.org.name").value("테스트기업"))
				.andExpect(jsonPath("$.onboarded").value(true))
				// 검증(Then): 쿠키가 정확히 두 개(액세스, 리프레시)여야 한다
				.andExpect(header().stringValues("Set-Cookie", iterableWithSize(2)))
				// 검증(Then): 액세스 쿠키는 HttpOnly, Lax, 전체 경로, 30분(1800초)이다
				.andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
						containsString("terre_token=fake-token"),
						containsString("HttpOnly"),
						containsString("SameSite=Lax"),
						containsString("Path=/;"),
						containsString("Max-Age=1800")))))
				// 검증(Then): 리프레시 쿠키는 HttpOnly, Strict, /api/v1/auth 경로, 14일(1209600초)이다
				.andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
						containsString("terre_refresh=fake-refresh"),
						containsString("HttpOnly"),
						containsString("SameSite=Strict"),
						containsString("Path=/api/v1/auth"),
						containsString("Max-Age=1209600")))));
	}

	@Test
	void 로그인_도메인_예외를_상태코드와_code_로_바꾼다() throws Exception {
		// 로그인 서비스가 호출될 때마다 차례대로 던질 예외 3개: 인증 실패, 승인 대기, 정지
		CustomException invalid = new CustomException(ErrorCode.INVALID_CREDENTIALS);
		CustomException pending = new CustomException(ErrorCode.ACCOUNT_PENDING);
		CustomException disabled = new CustomException(ErrorCode.ACCOUNT_DISABLED);
		given(loginService.login(anyString(), anyString())).willThrow(invalid, pending, disabled);

		// 1번째 호출 → 401 INVALID_CREDENTIALS
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
				.andExpect(status().is(401))
				.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
				.andExpect(jsonPath("$.message").value(invalid.getMessage()));

		// 2번째 호출 → 403 ACCOUNT_PENDING
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
				.andExpect(status().is(403))
				.andExpect(jsonPath("$.code").value("ACCOUNT_PENDING"))
				.andExpect(jsonPath("$.message").value(pending.getMessage()));

		// 3번째 호출 → 403 ACCOUNT_DISABLED
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
				.andExpect(status().is(403))
				.andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"))
				.andExpect(jsonPath("$.message").value(disabled.getMessage()));
	}

	@Test
	void 로그아웃하면_액세스_jti_와_리프레시로_서비스를_부르고_204_와_쿠키_두_개_삭제를_내려준다() throws Exception {
		// 실행(When): 액세스 JWT(jti-1)와 리프레시 쿠키(old-refresh)를 붙여 로그아웃한다
		mvc.perform(post("/api/v1/auth/logout")
				.with(jwt().jwt(j -> j.claim("jti", "jti-1").subject("1")))
				.cookie(new Cookie(SecurityConfig.REFRESH_COOKIE, "old-refresh")))
				// 검증(Then): 본문 없이 204 여야 한다
				.andExpect(status().isNoContent())
				// 검증(Then): 쿠키 삭제가 정확히 두 개여야 한다
				.andExpect(header().stringValues("Set-Cookie", iterableWithSize(2)))
				// 검증(Then): 액세스 쿠키 삭제 (같은 Path=/ 여야 브라우저가 지운다)
				.andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
						containsString("terre_token="),
						containsString("Path=/;"),
						containsString("Max-Age=0")))))
				// 검증(Then): 리프레시 쿠키 삭제 (같은 Path=/api/v1/auth 여야 브라우저가 지운다)
				.andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
						containsString("terre_refresh="),
						containsString("Path=/api/v1/auth"),
						containsString("Max-Age=0")))));

		// 검증(Then): 서버 쪽 토큰도 폐기되도록 jti 와 리프레시 원문으로 서비스를 불러야 한다
		verify(loginSessionService).logout("jti-1", "old-refresh");
	}

	@Test
	void 쿠키와_JWT_가_없어도_로그아웃은_204_이고_서비스를_null_로_부른다() throws Exception {
		// 실행(When): 아무것도 붙이지 않고 로그아웃한다
		mvc.perform(post("/api/v1/auth/logout"))
				// 검증(Then): 이미 로그아웃된 상태여도 204 여야 한다
				.andExpect(status().isNoContent())
				// 검증(Then): 쿠키 삭제 두 개는 그대로 내려준다
				.andExpect(header().stringValues("Set-Cookie", iterableWithSize(2)));

		// 검증(Then): 폐기할 값이 없음을 서비스에 null 로 알린다
		verify(loginSessionService).logout(null, null);
	}

	@Test
	void 리프레시_쿠키로_호출하면_204_와_새_쿠키_두_개를_내려준다() throws Exception {
		// 준비(Given): 옛 리프레시 "old-refresh" 를 내면 새 액세스(new-token, 30분)와 새 리프레시(new-refresh)가 나온다
		given(loginSessionService.refresh("old-refresh")).willReturn(new LoginSession(
				new IssuedAccessToken("new-token", "new-jti", Duration.ofMinutes(30)), "new-refresh"));

		// 실행(When): 액세스 쿠키·JWT 없이 리프레시 쿠키만 붙여 호출한다 (액세스가 만료된 상황)
		mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(SecurityConfig.REFRESH_COOKIE, "old-refresh")))
				// 검증(Then): 본문 없이 204 여야 한다 (로그인 정보는 이미 프론트가 갖고 있다)
				.andExpect(status().isNoContent())
				// 검증(Then): 쿠키는 정확히 두 개(액세스, 리프레시)여야 한다
				.andExpect(header().stringValues("Set-Cookie", iterableWithSize(2)))
				// 검증(Then): 새 액세스 쿠키는 HttpOnly, Lax, 전체 경로, 30분(1800초)이다
				.andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
						containsString("terre_token=new-token"),
						containsString("HttpOnly"),
						containsString("SameSite=Lax"),
						containsString("Path=/;"),
						containsString("Max-Age=1800")))))
				// 검증(Then): 새 리프레시 쿠키는 HttpOnly, Strict, /api/v1/auth 경로, 14일(1209600초)이다
				.andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
						containsString("terre_refresh=new-refresh"),
						containsString("HttpOnly"),
						containsString("SameSite=Strict"),
						containsString("Path=/api/v1/auth"),
						containsString("Max-Age=1209600")))));
	}

	@Test
	void 리프레시_쿠키가_없으면_서비스를_부르지_않고_401() throws Exception {
		// 실행(When): 쿠키 없이 호출한다
		mvc.perform(post("/api/v1/auth/refresh"))
				// 검증(Then): 인증이 필요한 상태이므로 401 이어야 한다
				.andExpect(status().isUnauthorized())
				// 검증(Then): 오류 code 는 INVALID_REFRESH_TOKEN 이어야 프론트가 로그인 화면으로 보낸다
				.andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

		// 검증(Then): 쿠키가 없으니 서비스는 한 번도 불리면 안 된다
		verifyNoInteractions(loginSessionService);
	}

	@Test
	void 잘못된_리프레시면_401_과_두_쿠키_삭제를_내려준다() throws Exception {
		// 준비(Given): 모르는·재사용된 리프레시를 내면 서비스가 INVALID_REFRESH_TOKEN 을 던진다
		given(loginSessionService.refresh("bad-refresh"))
				.willThrow(new CustomException(ErrorCode.INVALID_REFRESH_TOKEN));

		// 실행(When): 잘못된 리프레시 쿠키로 호출한다
		mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(SecurityConfig.REFRESH_COOKIE, "bad-refresh")))
				// 검증(Then): 401 과 code INVALID_REFRESH_TOKEN 이어야 한다
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"))
				// 검증(Then): 쓸모없어진 쿠키를 브라우저가 계속 보내지 않도록 두 개 모두 내려준다
				.andExpect(header().stringValues("Set-Cookie", iterableWithSize(2)))
				// 검증(Then): 액세스 쿠키 삭제 (같은 Path=/ 여야 브라우저가 지운다)
				.andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
						containsString("terre_token="),
						containsString("Path=/;"),
						containsString("Max-Age=0")))))
				// 검증(Then): 리프레시 쿠키 삭제 (같은 Path=/api/v1/auth 여야 브라우저가 지운다)
				.andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
						containsString("terre_refresh="),
						containsString("Path=/api/v1/auth"),
						containsString("Max-Age=0")))));
	}

	@Test
	void 저장소_장애가_나면_503_과_SERVICE_UNAVAILABLE_로_답한다() throws Exception {
		// 준비(Given): 로그인 서비스가 Redis 응답 제한 시간 초과(저장소 장애)를 던진다
		given(loginService.login(anyString(), anyString()))
				.willThrow(new QueryTimeoutException("Redis command timed out"));

		// 실행(When) + 검증(Then): 서버 오류가 새지 않고 503 과 code SERVICE_UNAVAILABLE 로 바뀌어야 한다
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
				// 검증(Then): 사용자가 "잠시 뒤 다시 시도" 할 수 있도록 503 이어야 한다
				.andExpect(status().isServiceUnavailable())
				// 검증(Then): 프론트가 구분할 수 있게 code 는 SERVICE_UNAVAILABLE 이어야 한다
				.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
	}

	@Test
	void 인증_없이도_error_경로는_열려_있어_실제_상태가_401_로_가려지지_않는다() throws Exception {
		// 실행(When): 토큰 없이 /error 를 부른다 (컨트롤러 밖에서 난 오류가 이 경로로 넘어온다)
		mvc.perform(get("/error"))
				// 검증(Then): 인증 요구(401)에 막히지 않고 오류 컨트롤러가 답해야 하므로 500 이다
				.andExpect(status().isInternalServerError());
	}

	@Test
	void 토큰이_없으면_내_정보는_401() throws Exception {
		mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
	}

	@Test
	void 유효한_토큰이면_sub_회원의_내_정보를_내려준다() throws Exception {
		given(meService.me(7L)).willReturn(profile);

		mvc.perform(get("/api/v1/me").with(jwt().jwt(j -> j.subject("7"))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(7))
				.andExpect(jsonPath("$.role").value("CORP"))
				.andExpect(jsonPath("$.org.name").value("테스트기업"))
				.andExpect(jsonPath("$.onboarded").value(true));
	}
}
