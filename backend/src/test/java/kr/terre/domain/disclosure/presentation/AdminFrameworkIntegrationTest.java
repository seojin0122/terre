package kr.terre.domain.disclosure.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.disclosure.application.FrameworkService;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * 관리자 공시 기준 등록·수정 API(/api/v1/admin/frameworks)의 HTTP 연결(권한·검증·응답·저장)을 확인하고
 * 모든 변경을 트랜잭션 롤백으로 되돌린다. framework 표는 기업과 무관한 전역 기준표라 별도 스키마 격리 없이 쓴다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Transactional
class AdminFrameworkIntegrationTest {

	// V13 마이그레이션이 모든 테스트 DB에 미리 심어 둔 코드. 중복 등록·정상 수정 테스트에 쓴다.
	private static final String EXISTING_CODE = "TNFD";
	// 어떤 테스트 DB에도 없는 새 코드. 정상 등록 테스트에 쓴다.
	private static final String NEW_CODE = "ZZTEST";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired EntityManager em;
	@Autowired ObjectMapper mapper;
	// 지표 엑셀 검사가 허용 코드를 읽어 오는 서비스. 등록 거절 뒤 그 목록이 그대로인지 본다.
	@Autowired FrameworkService frameworkService;

	// ADMIN 역할로 로그인한 것처럼 흉내 내는 토큰.
	private ActorAuthenticationToken adminToken;
	// CORP 역할로 로그인한 것처럼 흉내 내는 토큰(관리자 전용 API 이므로 거절돼야 한다).
	private ActorAuthenticationToken corpToken;

	@BeforeEach
	void 역할별_로그인_토큰을_준비한다() {
		// 1) ADMIN 권한을 가진 JWT 와 Actor 를 담은 인증 토큰을 만든다. subject 값은 임의의 회원 번호다.
		Jwt adminJwt = Jwt.withTokenValue("admin-framework-test").header("alg", "none").subject("1").build();
		adminToken = new ActorAuthenticationToken(adminJwt, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")),
				new Actor(1L, MemberRole.ADMIN, null));
		// 2) CORP 권한을 가진 JWT 와 Actor 를 담은 인증 토큰을 만든다. 관리자 전용 API 는 이 역할을 거절해야 한다.
		Jwt corpJwt = Jwt.withTokenValue("corp-framework-test").header("alg", "none").subject("2").build();
		corpToken = new ActorAuthenticationToken(corpJwt, List.of(new SimpleGrantedAuthority("ROLE_CORP")),
				new Actor(2L, MemberRole.CORP, 1L));
	}

	@Test
	void ADMIN이_새_코드를_등록하면_201과_등록된_값을_돌려주고_DB에_저장한다() throws Exception {
		// 준비(Given): 아직 DB에 없는 새 코드로 등록 요청 본문을 만든다.
		String body = registerBody(NEW_CODE, "새 공시 기준", "2026", 99);

		// 실행(When): ADMIN 토큰으로 등록 API 를 호출한다.
		MvcResult result = mvc.perform(post("/api/v1/admin/frameworks").with(authentication(adminToken))
				.contentType(MediaType.APPLICATION_JSON).content(body))
				// 검증(Then): 새로 만들어졌으므로 201 Created 여야 한다.
				.andExpect(status().isCreated())
				// 응답 JSON 의 각 칸이 요청과 같아야 한다(등록 결과를 그대로 돌려줘야 하므로).
				.andExpect(jsonPath("$.code").value(NEW_CODE))
				.andExpect(jsonPath("$.name").value("새 공시 기준"))
				.andExpect(jsonPath("$.version").value("2026"))
				.andExpect(jsonPath("$.sort").value(99))
				.andReturn();

		// DB 에도 실제로 한 줄이 저장돼야 한다(응답만 맞고 저장이 안 되면 안 되므로).
		// JPA 가 아직 flush 를 안 했을 수 있으니, JdbcTemplate 순수 SQL 로 조회하기 전에 직접 flush 한다.
		em.flush();
		Map<String, Object> row = jdbc.queryForMap("select code, name, version, sort from framework where code = ?",
				NEW_CODE);
		assertThat(row.get("name")).isEqualTo("새 공시 기준");
		assertThat(row.get("version")).isEqualTo("2026");
		assertThat(row.get("sort")).isEqualTo(99);

		// 추가 검증(7단계): 새로 등록한 코드가 기업 첫 설정이 쓰는 목록(GET /api/v1/frameworks)에도
		// 코드 수정 없이 바로 나와야 한다(그 API 는 같은 framework 표를 그대로 조회하기 때문).
		mvc.perform(get("/api/v1/frameworks").with(authentication(adminToken)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.code == '" + NEW_CODE + "')].name").value("새 공시 기준"));
	}

	@Test
	void ADMIN이_이미_있는_코드로_등록하면_409이다() throws Exception {
		// 준비(Given): V13 에 이미 심어져 있는 코드로 등록 요청 본문을 만든다.
		String body = registerBody(EXISTING_CODE, "중복 시도", "9999", 1);

		// 실행 + 검증: 이미 있는 코드이므로 409 Conflict 로 거절돼야 한다.
		mvc.perform(post("/api/v1/admin/frameworks").with(authentication(adminToken))
				.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isConflict());
	}

	@Test
	void ADMIN이_있는_코드를_수정하면_200과_수정된_값을_돌려주고_DB도_바뀐다() throws Exception {
		// 준비(Given): 이미 있는 코드를 새 이름 · 버전 · 정렬 값으로 바꾸는 수정 요청 본문을 만든다(본문에는 code 를 넣지 않는다).
		String body = updateBody("수정된 이름", "2099", 7);

		// 실행(When): ADMIN 토큰으로 경로의 코드를 수정 API 로 호출한다.
		mvc.perform(put("/api/v1/admin/frameworks/{code}", EXISTING_CODE).with(authentication(adminToken))
				.contentType(MediaType.APPLICATION_JSON).content(body))
				// 검증(Then): 수정이므로 200 OK 여야 한다.
				.andExpect(status().isOk())
				// 응답에는 경로의 코드와 수정된 값이 담겨 있어야 한다.
				.andExpect(jsonPath("$.code").value(EXISTING_CODE))
				.andExpect(jsonPath("$.name").value("수정된 이름"))
				.andExpect(jsonPath("$.version").value("2099"))
				.andExpect(jsonPath("$.sort").value(7));

		// DB 의 그 코드 행도 수정된 값으로 바뀌어 있어야 한다.
		em.flush();
		Map<String, Object> row = jdbc.queryForMap("select name, version, sort from framework where code = ?",
				EXISTING_CODE);
		assertThat(row.get("name")).isEqualTo("수정된 이름");
		assertThat(row.get("version")).isEqualTo("2099");
		assertThat(row.get("sort")).isEqualTo(7);
	}

	@Test
	void ADMIN이_없는_코드를_수정하면_404이다() throws Exception {
		// 준비(Given): 어떤 테스트 DB에도 없는 코드로 수정 요청 본문을 만든다.
		String body = updateBody("없는 코드 수정", "1", 1);

		// 실행 + 검증: 수정할 대상이 없으므로 404 Not Found 여야 한다.
		mvc.perform(put("/api/v1/admin/frameworks/{code}", NEW_CODE).with(authentication(adminToken))
				.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isNotFound());
	}

	@Test
	void CORP_역할은_등록과_수정_모두_403이다() throws Exception {
		// 실행 + 검증(등록): 관리자가 아닌 CORP 역할로 등록을 시도하면 403 Forbidden 이어야 한다.
		mvc.perform(post("/api/v1/admin/frameworks").with(authentication(corpToken))
				.contentType(MediaType.APPLICATION_JSON).content(registerBody(NEW_CODE, "이름", "1", 1)))
				.andExpect(status().isForbidden());

		// 실행 + 검증(수정): 관리자가 아닌 CORP 역할로 수정을 시도해도 403 Forbidden 이어야 한다.
		mvc.perform(put("/api/v1/admin/frameworks/{code}", EXISTING_CODE).with(authentication(corpToken))
				.contentType(MediaType.APPLICATION_JSON).content(updateBody("이름", "1", 1)))
				.andExpect(status().isForbidden());
	}

	@Test
	void 로그인하지_않으면_등록과_수정_모두_401이다() throws Exception {
		// 실행 + 검증(등록): 인증 토큰 없이 등록을 시도하면 401 Unauthorized 여야 한다(관리자 경로는 로그인부터 필요).
		mvc.perform(post("/api/v1/admin/frameworks")
				.contentType(MediaType.APPLICATION_JSON).content(registerBody(NEW_CODE, "이름", "1", 1)))
				.andExpect(status().isUnauthorized());

		// 실행 + 검증(수정): 인증 토큰 없이 수정을 시도해도 401 Unauthorized 여야 한다.
		mvc.perform(put("/api/v1/admin/frameworks/{code}", EXISTING_CODE)
				.contentType(MediaType.APPLICATION_JSON).content(updateBody("이름", "1", 1)))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void 등록시_코드가_구분자로만_되어_있으면_400이고_저장하지_않는다() throws Exception {
		// 준비(Given): 밑줄만 있는 코드("___"). 지표 엑셀 검사에서는 구분자를 지우면 빈 코드가 되어 쓸 수 없다.
		String body = registerBody("___", "구분자만 있는 기준", "1", 1);

		// 실행 + 검증: 등록 단계에서 400(FRAMEWORK_CODE_INVALID)으로 거절해야 한다.
		mvc.perform(post("/api/v1/admin/frameworks").with(authentication(adminToken))
				.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("FRAMEWORK_CODE_INVALID"));

		// 검증(Then): DB 에도 저장되지 않아야 한다.
		em.flush();
		assertThat(jdbc.queryForObject("select count(*) from framework where code = ?", Integer.class, "___"))
				.isZero();
	}

	@Test
	void 기존_ESRS_E4와_대소문자만_다른_코드를_등록하면_409이고_기존_코드는_그대로_남는다() throws Exception {
		// 준비(Given): V13 에 심어 둔 "ESRS_E4"와 정규화하면 같아지는 "esrs_e4"로 등록 요청 본문을 만든다.
		String body = registerBody("esrs_e4", "소문자 ESRS", "1", 1);

		// 실행 + 검증: 엑셀 검사에서 같은 코드로 읽히므로 409(FRAMEWORK_CODE_CONFLICT)로 거절해야 한다.
		mvc.perform(post("/api/v1/admin/frameworks").with(authentication(adminToken))
				.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("FRAMEWORK_CODE_CONFLICT"));

		// 검증(Then): 엑셀 검사가 쓰는 기준코드 목록에 "esrs_e4"가 끼지 않고 "ESRS_E4"만 남아야 한다.
		//    목록에 정규화 키가 겹치는 코드가 없으므로 기존 ESRS_E4 행은 계속 정상 인식된다
		//    (등록 코드 그대로의 인식은 CompanyWorkbookIntegrityTest 의 "ESRS_E4, ESRS_E4" 사례가 확인한다).
		em.flush();
		assertThat(frameworkService.allCodes()).contains("ESRS_E4").doesNotContain("esrs_e4");
	}

	@Test
	void 등록시_이름이_빈_문자열이면_400이다() throws Exception {
		// 준비(Given): name 칸을 빈 문자열로 둔 등록 요청 본문을 만든다(@NotBlank 검증 대상).
		String body = registerBody(NEW_CODE, "", "1", 1);

		// 실행 + 검증: 검증 실패이므로 400 Bad Request 여야 한다.
		mvc.perform(post("/api/v1/admin/frameworks").with(authentication(adminToken))
				.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isBadRequest());
	}

	// 등록 요청(AdminFrameworkRequest) 본문 JSON 문자열을 만든다. code 를 포함한다.
	private String registerBody(String code, String name, String version, Integer sort) {
		Map<String, Object> request = new LinkedHashMap<>();
		request.put("code", code);
		request.put("name", name);
		request.put("version", version);
		request.put("sort", sort);
		return mapper.writeValueAsString(request);
	}

	// 수정 요청(AdminFrameworkUpdateRequest) 본문 JSON 문자열을 만든다. code 는 경로로 받으므로 본문에는 넣지 않는다.
	private String updateBody(String name, String version, Integer sort) {
		Map<String, Object> request = new LinkedHashMap<>();
		request.put("name", name);
		request.put("version", version);
		request.put("sort", sort);
		return mapper.writeValueAsString(request);
	}
}
