package kr.terre.domain.member.presentation;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.iterableWithSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Duration;
import kr.terre.TerreProperties;
import kr.terre.domain.member.application.LoginService;
import kr.terre.domain.member.application.LoginSession;
import kr.terre.domain.member.application.LoginSessionService;
import kr.terre.domain.member.application.MeService;
import kr.terre.domain.member.application.OnboardingService;
import kr.terre.domain.member.application.SignupRequest;
import kr.terre.domain.member.application.SignupResult;
import kr.terre.domain.member.application.SignupService;
import kr.terre.domain.member.model.Member;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.domain.member.model.MyProfile;
import kr.terre.domain.member.model.OrgRef;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.token.IssuedAccessToken;
import kr.terre.global.security.config.SecurityConfig;
import kr.terre.domain.member.model.MemberRepository;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
	// 가입 서비스 가짜(회원을 만들고 저장하는 일은 여기서 하지 않는다)
	@MockitoBean
	SignupService signupService;
	// 첫 설정(온보딩) 서비스 가짜(회원 조회·저장은 여기서 하지 않는다)
	@MockitoBean
	OnboardingService onboardingService;

	private final Member member = new Member(7L, 10L, "user@example.com", "hash", "홍길동", MemberRole.CORP,
			MemberStatus.ACTIVE, true, null, null);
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
	void 가입에_성공하면_201_과_내_정보를_내려주고_로그인_쿠키_두_개를_내려준다() throws Exception {
		// 준비(Given): 가입 요청 본문(JSON)이다
		String body = "{\"email\":\"new@example.com\",\"password\":\"fake-pass\",\"name\":\"김가입\","
				+ "\"orgName\":\"새기업\",\"agreedTerms\":true}";
		// 준비(Given): 가입 서비스가 만들어 돌려줄 새 회원(바로 쓸 수 있는 ACTIVE, 첫 설정 전)이다
		Member created = new Member(9L, 20L, "new@example.com", "hash", "김가입", MemberRole.CORP,
				MemberStatus.ACTIVE, false, null, null);
		// 준비(Given): 같은 값의 가입 요청이 들어오면 서비스는 위 회원과 그 회원의 새 세션(액세스 fake-token 30분, 리프레시 원문 fake-refresh)을 돌려준다
		given(signupService.signup(new SignupRequest("new@example.com", "fake-pass", "김가입", "새기업", true)))
				.willReturn(new SignupResult(created, new LoginSession(
						new IssuedAccessToken("fake-token", "fake-jti", Duration.ofMinutes(30)), "fake-refresh")));
		// 준비(Given): 그 회원의 내 정보(기업 20번, onboarded=false)다
		given(meService.profileOf(created)).willReturn(
				new MyProfile(9L, "new@example.com", "김가입", MemberRole.CORP, new OrgRef(20L, "새기업"), false));

		// 실행(When): 로그인(jwt) 없이 가입을 요청한다
		mvc.perform(post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
				// 검증(Then): 새로 만들어졌으니 201 Created 여야 한다
				.andExpect(status().isCreated())
				// 검증(Then): 본문은 기존 내 정보(Me) 모양 그대로다
				.andExpect(jsonPath("$.id").value(9))
				.andExpect(jsonPath("$.email").value("new@example.com"))
				.andExpect(jsonPath("$.role").value("CORP"))
				.andExpect(jsonPath("$.org.name").value("새기업"))
				// 검증(Then): 첫 설정 전이므로 onboarded 는 false 여야 한다
				.andExpect(jsonPath("$.onboarded").value(false))
				// 검증(Then): 가입 직후 로그인된 상태여야 하므로 Set-Cookie 가 정확히 두 개(액세스, 리프레시)여야 한다
				.andExpect(header().stringValues("Set-Cookie", iterableWithSize(2)))
				// 검증(Then): 액세스 쿠키(terre_token)는 자바스크립트가 못 읽는 HttpOnly 여야 한다
				.andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
						containsString("terre_token=fake-token"),
						containsString("HttpOnly")))))
				// 검증(Then): 리프레시 쿠키(terre_refresh)도 HttpOnly 여야 한다
				.andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
						containsString("terre_refresh=fake-refresh"),
						containsString("HttpOnly")))));
	}

	// 한 가지만 틀린 입력과 기대 문구 5줄(나머지 필드는 올바른 값). 열 순서: 이메일, 비밀번호, 이름, 회사 이름, 약관 동의, 기대 문구
	@ParameterizedTest
	@CsvSource({
			// 이메일에 @ 가 없다
			"not-an-email, fake-pass, 김가입, 새기업, true, 이메일 형식이 맞지 않습니다.",
			// 비밀번호가 7자다(8자 미만)
			"new@example.com, 1234567, 김가입, 새기업, true, 비밀번호는 8자 이상이어야 합니다.",
			// 이름이 공백뿐이다
			"new@example.com, fake-pass, '   ', 새기업, true, 이름을 적어 주세요.",
			// 회사 이름이 공백뿐이다
			"new@example.com, fake-pass, 김가입, '   ', true, 회사 이름을 적어 주세요.",
			// 약관에 동의하지 않았다
			"new@example.com, fake-pass, 김가입, 새기업, false, 이용약관과 개인정보 처리방침에 동의해 주세요."
	})
	void 잘못된_가입_입력은_400_INVALID_REQUEST_와_이유_문구로_거절하고_서비스를_부르지_않는다(String email, String password,
			String name, String orgName, boolean agreedTerms, String message) throws Exception {
		// 준비(Given): 받은 값을 가입 요청 JSON 으로 조립한다
		String body = "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"name\":\"" + name
				+ "\",\"orgName\":\"" + orgName + "\",\"agreedTerms\":" + agreedTerms + "}";

		// 실행(When): 한 가지가 잘못된 본문으로 가입을 요청한다
		mvc.perform(post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
				// 검증(Then): 입력 오류이므로 400 이어야 한다
				.andExpect(status().isBadRequest())
				// 검증(Then): 프론트가 구분할 code 는 INVALID_REQUEST 여야 한다
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
				// 검증(Then): 사용자에게 보여 줄 이유 문구가 그 규칙의 문구여야 한다
				.andExpect(jsonPath("$.message").value(message));

		// 검증(Then): 거절된 요청은 서비스까지 가면 안 된다
		verifyNoInteractions(signupService);
	}

	// 저장(skipped=false)인데 공시 기준이 없는 두 입력: frameworkCodes 가 아예 없음(null) / 빈 목록
	@ParameterizedTest
	@ValueSource(strings = {
			"{\"userType\":\"PLANNING\",\"skipped\":false}",
			"{\"userType\":\"PLANNING\",\"frameworkCodes\":[],\"skipped\":false}"
	})
	void 저장인데_공시_기준이_없거나_비어_있으면_400_INVALID_REQUEST_로_거절하고_서비스를_부르지_않는다(String body) throws Exception {
		// 실행(When): 로그인한 회원 7번이 공시 기준 없이 저장(skipped=false)을 요청한다
		mvc.perform(put("/api/v1/me/onboarding")
				.with(jwt().jwt(j -> j.subject("7")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
				// 검증(Then): 입력 오류이므로 400 이어야 한다
				.andExpect(status().isBadRequest())
				// 검증(Then): 프론트가 구분할 code 는 INVALID_REQUEST 여야 한다
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
				// 검증(Then): 사용자에게 보여 줄 이유 문구가 프론트 가짜 API 와 같아야 한다
				.andExpect(jsonPath("$.message").value("공시 기준을 하나 이상 골라 주세요."));

		// 검증(Then): 거절된 요청은 서비스까지 가면 안 된다
		verifyNoInteractions(onboardingService);
	}

	@Test
	void 로그인_도메인_예외를_상태코드와_code_로_바꾼다() throws Exception {
		// 로그인 서비스가 호출될 때마다 차례대로 던질 예외 2개: 인증 실패, 정지
		CustomException invalid = new CustomException(ErrorCode.INVALID_CREDENTIALS);
		CustomException disabled = new CustomException(ErrorCode.ACCOUNT_DISABLED);
		given(loginService.login(anyString(), anyString())).willThrow(invalid, disabled);

		// 1번째 호출 → 401 INVALID_CREDENTIALS
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
				.andExpect(status().is(401))
				.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
				.andExpect(jsonPath("$.message").value(invalid.getMessage()));

		// 2번째 호출 → 403 ACCOUNT_DISABLED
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

	@Test
	void 폐기된_접속_쿠키가_남아_있어도_가입과_로그인은_인증_없이_처리한다() throws Exception {
		// 준비(Given): 서버에서 폐기돼 해석할 수 없는 접속 쿠키 값(브라우저에 남은 옛 쿠키)이다
		Cookie staleToken = new Cookie("terre_token", "revoked.stale.token");
		// 준비(Given): 가입 요청 한 건과 그 결과로 만들어지는 회원 9번, 로그인 요청 한 건과 회원 7번의 세션
		String signupBody = "{\"email\":\"new@example.com\",\"password\":\"fake-pass\",\"name\":\"김가입\","
				+ "\"orgName\":\"새기업\",\"agreedTerms\":true}";
		Member created = new Member(9L, 20L, "new@example.com", "hash", "김가입", MemberRole.CORP,
				MemberStatus.ACTIVE, false, null, null);
		given(signupService.signup(new SignupRequest("new@example.com", "fake-pass", "김가입", "새기업", true)))
				.willReturn(new SignupResult(created, new LoginSession(
						new IssuedAccessToken("fake-token", "fake-jti", Duration.ofMinutes(30)), "fake-refresh")));
		given(meService.profileOf(created)).willReturn(
				new MyProfile(9L, "new@example.com", "김가입", MemberRole.CORP, new OrgRef(20L, "새기업"), false));
		given(loginService.login("user@example.com", "fake-pass")).willReturn(member);
		given(loginSessionService.start(member)).willReturn(new LoginSession(
				new IssuedAccessToken("fake-token-2", "fake-jti-2", Duration.ofMinutes(30)), "fake-refresh-2"));
		given(meService.profileOf(member)).willReturn(profile);

		// 실행(When) + 검증(Then): 옛 쿠키를 들고 가입해도 401 이 아니라 201 로 새 계정이 만들어져야 한다
		mvc.perform(post("/api/v1/auth/signup").cookie(staleToken).contentType(MediaType.APPLICATION_JSON)
				.content(signupBody))
				.andExpect(status().isCreated());
		// 실행(When) + 검증(Then): 옛 쿠키를 들고 로그인해도 401 이 아니라 200 으로 계정을 바꿀 수 있어야 한다
		mvc.perform(post("/api/v1/auth/login").cookie(staleToken).contentType(MediaType.APPLICATION_JSON)
				.content(LOGIN_BODY))
				.andExpect(status().isOk());
	}

	@Test
	void 정지되거나_삭제된_회원의_유효한_쿠키가_남아_있어도_가입_로그인_로그아웃이_처리된다() throws Exception {
		// 준비(Given): 서명·만료·허용 목록 검사는 통과하는 접속 토큰이다(허용 목록 검사 가짜는 모두 통과시킨다)
		given(accessTokenActiveValidator.validate(any())).willReturn(OAuth2TokenValidatorResult.success());
		// 준비(Given): 7번 회원은 정지(DISABLED)됐고, 8번 회원은 삭제돼 저장소에 없다
		Member disabledMember = new Member(7L, 10L, "user@example.com", "hash", "홍길동", MemberRole.CORP,
				MemberStatus.DISABLED, true, null, null);
		given(memberRepository.findById(7L)).willReturn(Optional.of(disabledMember));
		given(memberRepository.findById(8L)).willReturn(Optional.empty());
		Cookie disabledCookie = new Cookie("terre_token", signedToken("7"));
		Cookie deletedCookie = new Cookie("terre_token", signedToken("8"));
		// 준비(Given): 새 계정 가입과 다른 계정(7번 회원이 아니라 새 회원) 로그인이 돌려줄 값
		String signupBody = "{\"email\":\"new@example.com\",\"password\":\"fake-pass\",\"name\":\"김가입\","
				+ "\"orgName\":\"새기업\",\"agreedTerms\":true}";
		Member created = new Member(9L, 20L, "new@example.com", "hash", "김가입", MemberRole.CORP,
				MemberStatus.ACTIVE, false, null, null);
		given(signupService.signup(new SignupRequest("new@example.com", "fake-pass", "김가입", "새기업", true)))
				.willReturn(new SignupResult(created, new LoginSession(
						new IssuedAccessToken("fake-token", "fake-jti", Duration.ofMinutes(30)), "fake-refresh")));
		given(meService.profileOf(created)).willReturn(
				new MyProfile(9L, "new@example.com", "김가입", MemberRole.CORP, new OrgRef(20L, "새기업"), false));
		given(loginService.login("user@example.com", "fake-pass")).willReturn(created);
		// 준비(Given): 로그인은 컨트롤러가 세션을 따로 시작하므로, 로그인한 회원(9번)의 세션 값도 정한다
		given(loginSessionService.start(created)).willReturn(new LoginSession(
				new IssuedAccessToken("fake-token", "fake-jti", Duration.ofMinutes(30)), "fake-refresh"));

		// 실행(When) + 검증(Then): 정지된 회원의 쿠키를 들고 가입해도 201 이어야 한다
		mvc.perform(post("/api/v1/auth/signup").cookie(disabledCookie).contentType(MediaType.APPLICATION_JSON)
				.content(signupBody))
				.andExpect(status().isCreated());
		// 실행(When) + 검증(Then): 정지된 회원의 쿠키를 들고 다른 계정으로 로그인해도 200 이어야 한다
		mvc.perform(post("/api/v1/auth/login").cookie(disabledCookie).contentType(MediaType.APPLICATION_JSON)
				.content(LOGIN_BODY))
				.andExpect(status().isOk());
		// 실행(When) + 검증(Then): 삭제된 회원의 쿠키를 들고 로그인해도 200 이어야 한다
		mvc.perform(post("/api/v1/auth/login").cookie(deletedCookie).contentType(MediaType.APPLICATION_JSON)
				.content(LOGIN_BODY))
				.andExpect(status().isOk());
		// 실행(When) + 검증(Then): 정지된 회원의 쿠키로 로그아웃해도 401 이 아니라 204 와 쿠키 두 개 삭제여야 한다
		mvc.perform(post("/api/v1/auth/logout").cookie(disabledCookie))
				.andExpect(status().isNoContent())
				.andExpect(header().stringValues("Set-Cookie", iterableWithSize(2)));
	}

	@Test
	void 정지된_회원이_리프레시_없이_액세스_쿠키만으로_로그아웃해도_그_액세스_jti_를_폐기한다() throws Exception {
		// 준비(Given): 서명·만료·허용 목록 검사는 통과하는 접속 토큰이다(허용 목록 검사 가짜는 모두 통과시킨다)
		given(accessTokenActiveValidator.validate(any())).willReturn(OAuth2TokenValidatorResult.success());
		// 준비(Given): 그 토큰의 주인 7번 회원은 정지(DISABLED)돼 회원 인증 변환기가 거절한다
		given(memberRepository.findById(7L)).willReturn(Optional.of(new Member(7L, 10L, "user@example.com", "hash",
				"홍길동", MemberRole.CORP, MemberStatus.DISABLED, true, null, null)));

		// 실행(When): 리프레시 쿠키 없이 7번 회원의 액세스 쿠키(jti-7)만 들고 로그아웃한다
		mvc.perform(post("/api/v1/auth/logout").cookie(new Cookie("terre_token", signedToken("7"))))
				// 검증(Then): 정지 회원이어도 204 와 쿠키 두 개 삭제여야 한다
				.andExpect(status().isNoContent())
				.andExpect(header().stringValues("Set-Cookie", iterableWithSize(2)));

		// 검증(Then): 회원 상태와 상관없이 제출된 유효한 액세스의 jti(jti-7)를 서비스에 넘겨 서버에서도 폐기해야 한다.
		//            그래야 나중에 회원이 다시 활성화돼도 만료 전의 옛 액세스 쿠키를 쓸 수 없다.
		verify(loginSessionService).logout("jti-7", null);
	}

	/** 시험용 비밀값(terre.jwt-secret)으로 서명한 접속 토큰을 만든다. 회원 번호(subject)만 정한다. */
	private static String signedToken(String subject) {
		var key = new SecretKeySpec(
				"fake-secret-fake-secret-fake-secret-0123".getBytes(StandardCharsets.UTF_8), "HmacSHA256");
		var encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
		var now = Instant.now();
		var claims = JwtClaimsSet.builder().subject(subject)
				.issuedAt(now).expiresAt(now.plusSeconds(1800)).id("jti-" + subject).build();
		var header = JwsHeader
				.with(MacAlgorithm.HS256).build();
		return encoder.encode(JwtEncoderParameters.from(header, claims))
				.getTokenValue();
	}
}
