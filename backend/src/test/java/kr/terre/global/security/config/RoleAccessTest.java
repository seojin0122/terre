package kr.terre.global.security.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kr.terre.TerreProperties;
import kr.terre.domain.member.model.MemberRepository;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// 역할별 경로 규칙: /admin/** 은 ADMIN, 나머지는 로그인한 모두.
@WebMvcTest(controllers = RoleAccessTest.PingController.class)
@Import({ SecurityConfig.class, RoleAccessTest.PingController.class })
@EnableConfigurationProperties(TerreProperties.class)
@TestPropertySource(properties = {
		"terre.jwt-secret=fake-secret-fake-secret-fake-secret-0123",
		"terre.access-ttl-minutes=30",
		"terre.refresh-ttl-days=14",
		"terre.cookie-secure=false"
})
class RoleAccessTest {

	// 경로 규칙만 확인하려고 "ok" 만 돌려주는 시험용 컨트롤러 두 개
	@RestController
	static class PingController {
		@GetMapping("/api/v1/admin/ping")
		String admin() {
			return "ok";
		}

		@GetMapping("/api/v1/ping")
		String common() {
			return "ok";
		}
	}

	// SecurityConfig 가 주입받는 토큰 검증기 가짜(진짜는 @Component 라 슬라이스에 안 뜬다). jwt() 요청은 검증기를 거치지 않는다
	@MockitoBean
	OAuth2TokenValidator<Jwt> accessTokenActiveValidator;
	// 변환기는 Converter 라서 슬라이스에 진짜가 뜬다. 그 진짜가 쓰는 회원 저장소 가짜(jwt() 요청은 변환기를 거치지 않는다)
	@MockitoBean
	MemberRepository memberRepository;

	@Autowired
	MockMvc mvc;

	// 권한 하나(ROLE_<역할>)를 가진 로그인 사용자 흉내
	private static org.springframework.test.web.servlet.request.RequestPostProcessor as(String role) {
		return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role));
	}

	@Test
	void 기업_담당자는_관리자_경로가_403_이다() throws Exception {
		// 실행(When) + 검증(Then): CORP 가 관리자 경로를 부르면 로그인했어도 권한이 없어 403 이어야 한다
		mvc.perform(get("/api/v1/admin/ping").with(as("CORP"))).andExpect(status().isForbidden());
	}

	@Test
	void 관리자는_관리자_경로가_200_이다() throws Exception {
		// 실행(When) + 검증(Then): ADMIN 은 통과해 본문 ok 를 받는다
		mvc.perform(get("/api/v1/admin/ping").with(as("ADMIN")))
				.andExpect(status().isOk())
				.andExpect(content().string("ok"));
	}

	@Test
	void 토큰이_없으면_401_이고_공통_경로는_어떤_역할이든_200_이다() throws Exception {
		// 실행(When) + 검증(Then): 토큰 없이 관리자 경로는 401(로그인부터 하라는 뜻)이다
		mvc.perform(get("/api/v1/admin/ping")).andExpect(status().isUnauthorized());
		// 실행(When) + 검증(Then): CORP 도 역할 제한 없는 공통 경로는 통과한다(규칙이 과하게 막지 않는지 확인)
		mvc.perform(get("/api/v1/ping").with(as("CORP"))).andExpect(status().isOk());
	}

	@Test
	void 위성지도_타일은_공개_지도_타일과_달리_로그인해야_받는다() throws Exception {
		// 서버의 브이월드 인증키로 받아 넘기는 경로라서, 공개하면 누구나 우리 키로 받아 가는 중계가 된다
		mvc.perform(get("/api/v1/tiles/basemap/satellite/10/872/405")).andExpect(status().isUnauthorized());
		// 비교: 보호지역 벡터 타일은 공개 경로라 인증 단계에서 막지 않는다(이 시험에는 그 컨트롤러가 없어 404)
		mvc.perform(get("/api/v1/tiles/protected/10/872/405.mvt")).andExpect(status().isNotFound());
	}

	@Test
	void 인증_API의_성공과_401과_403은_저장하거나_타일_ETag로_재사용하지_않는다() throws Exception {
		for (var request : java.util.List.of(
				get("/api/v1/ping").with(as("CORP")),
				get("/api/v1/admin/ping"),
				get("/api/v1/admin/ping").with(as("CORP")))) {
			mvc.perform(request.header("If-None-Match", "*"))
					.andExpect(header().string("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate"))
					.andExpect(header().doesNotExist("ETag"));
		}
	}
}
