package kr.terre.domain.disclosure.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.terre.domain.disclosure.model.OrgFrameworkRepository;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 공시 기준 바꾸기(PUT /api/v1/me/frameworks)와 보고서 공시 기준 조회(GET /api/v1/report/frameworks)를 실제 DB 로 확인한다.
 * 저장 실패 시 전체 롤백을 실제 트랜잭션으로 봐야 하므로 테스트 트랜잭션으로 감싸지 않고, 이 테스트가 만든 행만 지운다.
 * framework 표의 TNFD · GRI101 · ESRS_E4 · CDSB 는 V13 마이그레이션이 모든 DB 에 미리 심어 둔 코드다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, classes = {
		kr.terre.TerreBackendApplication.class, OrgFrameworkIntegrationTest.RollbackFailureConfig.class })
@AutoConfigureMockMvc
class OrgFrameworkIntegrationTest {

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	// 지정한 합성 기업의 실제 교체가 끝난 직후에만 실패시킨다. 다른 시험과 기업에는 영향을 주지 않는다.
	static volatile Long rollbackFailureOrg;
	static volatile boolean replacementCompletedBeforeFailure;

	// 이 테스트가 만든 기업 번호(정리할 때 쓴다)
	private final List<Long> orgIds = new ArrayList<>();
	// 바꿀 기업과, 바뀌면 안 되는 다른 기업
	private long orgId;
	private long otherOrgId;

	@BeforeEach
	void 기업_두_곳과_처음_고른_공시_기준을_준비한다() {
		rollbackFailureOrg = null;
		replacementCompletedBeforeFailure = false;
		// 준비(Given): 바꿀 기업은 [TNFD, GRI101], 다른 기업은 [GRI101] 을 고른 상태로 만든다
		orgId = 새_기업을_만든다();
		otherOrgId = 새_기업을_만든다();
		jdbc.update("insert into org_framework (org_id, framework_code) values (?, 'TNFD'), (?, 'GRI101')", orgId, orgId);
		jdbc.update("insert into org_framework (org_id, framework_code) values (?, 'GRI101')", otherOrgId);
	}

	@AfterEach
	void 만든_행만_지운다() {
		rollbackFailureOrg = null;
		// 정리: 이 테스트가 만든 스냅샷 · 공시 기준 -> 기업 순서로 지운다(외래키 순서)
		for (Long id : orgIds) {
			jdbc.update("delete from report_snapshot where org_id = ?", id);
			jdbc.update("delete from org_framework where org_id = ?", id);
		}
		for (Long id : orgIds) {
			jdbc.update("delete from organization where id = ?", id);
		}
	}

	@Test
	void 기업_담당자가_바꾸면_뺀_기준은_지우고_새_목록을_정렬_순서로_돌려주며_다시_조회해도_같다() throws Exception {
		// 준비(Given): TNFD 와 CDSB 를 정렬 순서(sort)대로 놓은 기대 목록(중복 TNFD 는 한 번만)
		List<String> expected = 정렬_순서대로("TNFD", "CDSB");

		// 실행(When)+검증(Then): [CDSB, TNFD, TNFD] 로 바꾸면 200 과 바뀐 목록(정렬 순서)이 와야 한다
		mvc.perform(put("/api/v1/me/frameworks").with(authentication(token(MemberRole.CORP, orgId)))
				.contentType(MediaType.APPLICATION_JSON).content("{\"frameworkCodes\":[\"CDSB\",\"TNFD\",\"TNFD\"]}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].code").value(contains(expected.toArray())))
				.andExpect(jsonPath("$[0].name").value(not(emptyOrNullString())));

		// 검증(Then): DB 에는 새 목록만 남아야 한다(선택에서 뺀 GRI101 은 지워진다)
		assertThat(저장된_코드(orgId)).containsExactlyInAnyOrder("TNFD", "CDSB");
		// 검증(Then): 기업 담당자가 다시 조회해도 같은 목록이어야 한다
		mvc.perform(get("/api/v1/report/frameworks").with(authentication(token(MemberRole.CORP, orgId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].code").value(contains(expected.toArray())));
		// 검증(Then): 컨설턴트가 그 기업을 골라 조회해도 같은 목록이어야 한다
		mvc.perform(get("/api/v1/report/frameworks").param("org", String.valueOf(orgId))
				.with(authentication(token(MemberRole.CONSULTANT, null))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].code").value(contains(expected.toArray())));
		// 검증(Then): 다른 기업의 공시 기준은 그대로여야 한다
		assertThat(저장된_코드(otherOrgId)).containsExactly("GRI101");
	}

	@Test
	void 입력이_틀리면_400_INVALID_REQUEST_와_문구를_돌려주고_목록은_그대로다() throws Exception {
		// 준비(Given): 빈 목록 · 필드 없음 · null · 없는 코드가 섞인 목록 · null 원소 · 깨진 JSON · 빈 본문
		List<String> bodies = List.of("{\"frameworkCodes\":[]}", "{}", "{\"frameworkCodes\":null}",
				"{\"frameworkCodes\":[\"CDSB\",\"NOPE\"]}", "{\"frameworkCodes\":[\"CDSB\",null]}", "{", "");

		for (String body : bodies) {
			// 실행(When)+검증(Then): 모두 400 과 {message, code=INVALID_REQUEST} 여야 한다
			mvc.perform(put("/api/v1/me/frameworks").with(authentication(token(MemberRole.CORP, orgId)))
					.contentType(MediaType.APPLICATION_JSON).content(body))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
					.andExpect(jsonPath("$.message").value(not(emptyOrNullString())));
			// 검증(Then): 거절된 요청은 아무것도 바꾸지 않는다(CDSB 가 들어가거나 기존 기준이 지워지면 안 된다)
			assertThat(저장된_코드(orgId)).as("본문 %s 뒤의 목록", body).containsExactlyInAnyOrder("TNFD", "GRI101");
		}
	}

	@Test
	void 저장_중에_실패하면_먼저_지운_기준까지_모두_되돌리고_503이다() throws Exception {
		// 준비(Given): 시험 기업의 실제 삭제·삽입(flush) 뒤, 커밋 전에 저장소 예외를 낸다.
		// DB 트리거나 함수를 만들지 않고도 실제 트랜잭션이 두 변경을 모두 되돌리는지 확인한다.
		rollbackFailureOrg = orgId;
		try {
			// 실행(When)+검증(Then): 저장소 실패는 503 SERVICE_UNAVAILABLE 로 답한다(원인은 응답에 싣지 않는다)
			mvc.perform(put("/api/v1/me/frameworks").with(authentication(token(MemberRole.CORP, orgId)))
					.contentType(MediaType.APPLICATION_JSON).content("{\"frameworkCodes\":[\"CDSB\"]}"))
					.andExpect(status().isServiceUnavailable())
					.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
		} finally {
			rollbackFailureOrg = null;
		}
		assertThat(replacementCompletedBeforeFailure).as("실제 교체가 끝난 뒤에 실패했는지").isTrue();
		// 검증(Then): 먼저 지웠던 TNFD · GRI101 까지 바꾸기 전 그대로여야 한다(전체 롤백)
		assertThat(저장된_코드(orgId)).containsExactlyInAnyOrder("TNFD", "GRI101");
	}

	@Test
	void 바꿀_권한이_없으면_403_FORBIDDEN_이고_로그인하지_않으면_401이며_목록은_그대로다() throws Exception {
		String body = "{\"frameworkCodes\":[\"CDSB\"]}";
		// 준비(Given): 컨설턴트 · 관리자 · 소속 기업 없는 기업 담당자
		List<ActorAuthenticationToken> denied = List.of(token(MemberRole.CONSULTANT, null),
				token(MemberRole.ADMIN, null), token(MemberRole.CORP, null));

		for (ActorAuthenticationToken who : denied) {
			// 실행(When)+검증(Then): 모두 403 과 {message, code=FORBIDDEN} 이어야 한다
			mvc.perform(put("/api/v1/me/frameworks").with(authentication(who))
					.contentType(MediaType.APPLICATION_JSON).content(body))
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("FORBIDDEN"))
					.andExpect(jsonPath("$.message").value("기업 담당자만 공시 기준을 바꿀 수 있습니다."));
		}
		// 실행(When)+검증(Then): 로그인하지 않은 요청은 401 이어야 한다
		mvc.perform(put("/api/v1/me/frameworks").contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isUnauthorized());
		// 검증(Then): 어느 요청도 목록을 바꾸지 않았어야 한다
		assertThat(저장된_코드(orgId)).containsExactlyInAnyOrder("TNFD", "GRI101");
	}

	@Test
	void 직원이_기업을_고르지_않고_조회하면_400_INVALID_REQUEST_다() throws Exception {
		for (MemberRole role : List.of(MemberRole.CONSULTANT, MemberRole.ADMIN)) {
			// 실행(When)+검증(Then): 컨설턴트 · 관리자가 org 없이 조회하면 400 과 {message, code=INVALID_REQUEST} 여야 한다
			mvc.perform(get("/api/v1/report/frameworks").with(authentication(token(role, null))))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
					.andExpect(jsonPath("$.message").value("기업을 먼저 골라 주세요."));
		}
	}

	@Test
	void 직원이_없는_기업_번호로_조회하면_200과_빈_목록이다() throws Exception {
		// 준비(Given): 어떤 기업에도 쓰이지 않은 번호
		long missingOrgId = 없는_기업_번호();

		for (MemberRole role : List.of(MemberRole.CONSULTANT, MemberRole.ADMIN)) {
			// 실행(When)+검증(Then): 거절하지 않고 200 과 빈 배열이어야 한다
			mvc.perform(get("/api/v1/report/frameworks").param("org", String.valueOf(missingOrgId))
					.with(authentication(token(role, null))))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.length()").value(0));
		}
	}

	@Test
	void 직원이_고른_기업에_고른_기준이_없으면_200과_빈_목록이다() throws Exception {
		// 준비(Given): 첫 설정을 건너뛰어 공시 기준을 하나도 고르지 않은 기업
		long emptyOrgId = 새_기업을_만든다();

		for (MemberRole role : List.of(MemberRole.CONSULTANT, MemberRole.ADMIN)) {
			// 실행(When)+검증(Then): 200 과 빈 배열이어야 한다
			mvc.perform(get("/api/v1/report/frameworks").param("org", String.valueOf(emptyOrgId))
					.with(authentication(token(role, null))))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.length()").value(0));
		}
	}

	@Test
	void 직원이_고른_기업의_목록을_정렬_순서대로_본다() throws Exception {
		// 준비(Given): 바꿀 기업이 고른 [TNFD, GRI101] 을 정렬 순서(sort)대로 놓은 기대 목록
		List<String> expected = 정렬_순서대로("TNFD", "GRI101");

		for (MemberRole role : List.of(MemberRole.CONSULTANT, MemberRole.ADMIN)) {
			// 실행(When)+검증(Then): 그 기업의 목록이 정렬 순서대로 와야 한다(다른 기업의 [GRI101] 이 아니다)
			mvc.perform(get("/api/v1/report/frameworks").param("org", String.valueOf(orgId))
					.with(authentication(token(role, null))))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$[*].code").value(contains(expected.toArray())));
		}
	}

	@Test
	void 기업_담당자는_org_를_생략하든_다른_기업이나_없는_기업을_주든_자기_기업_목록만_본다() throws Exception {
		// 준비(Given): 자기 기업이 고른 [TNFD, GRI101] 의 정렬 순서 목록. 다른 기업은 [GRI101] 이라 섞이면 구분된다
		List<String> expected = 정렬_순서대로("TNFD", "GRI101");
		// 준비(Given): org 생략 · 자기 기업 · 다른 기업 · 없는 기업
		List<String> orgParams = List.of("", String.valueOf(orgId), String.valueOf(otherOrgId),
				String.valueOf(없는_기업_번호()));

		for (String org : orgParams) {
			var request = get("/api/v1/report/frameworks").with(authentication(token(MemberRole.CORP, orgId)));
			if (!org.isEmpty()) {
				request.param("org", org);
			}
			// 실행(When)+검증(Then): 받은 org 와 상관없이 늘 자기 기업 목록이어야 한다(다른 기업 자료가 나가면 안 된다)
			mvc.perform(request)
					.andExpect(status().isOk())
					.andExpect(jsonPath("$[*].code").value(contains(expected.toArray())));
		}
	}

	@Test
	void 소속_기업이_없는_기업_담당자의_조회는_403이고_로그인하지_않은_조회는_401이다() throws Exception {
		// 실행(When)+검증(Then): 소속 기업이 없는 기업 담당자는 org 를 주어도 403 FORBIDDEN 이어야 한다
		mvc.perform(get("/api/v1/report/frameworks").param("org", String.valueOf(orgId))
				.with(authentication(token(MemberRole.CORP, null))))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		// 실행(When)+검증(Then): 로그인하지 않은 조회는 401 이어야 한다
		mvc.perform(get("/api/v1/report/frameworks").param("org", String.valueOf(orgId)))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void 바꿔도_예전에_만든_보고서_스냅샷과_파일_위치와_기준표는_그대로다() throws Exception {
		// 준비(Given): GRI101 기준으로 이미 만들어 둔 보고서 스냅샷 한 건(고정 데이터 · 파일 위치 포함)
		Long snapshotId = jdbc.queryForObject("""
				insert into report_snapshot (org_id, framework_code, format, status, data, file_path, finished_at)
				values (?, 'GRI101', 'PDF', 'DONE', '{"fixed": true, "items": 3}'::jsonb, 'reports/it/gri101.pdf', now())
				returning id""", Long.class, orgId);
		Map<String, Object> before = 스냅샷(snapshotId);

		// 실행(When): GRI101 을 빼고 [TNFD] 로 바꾼다
		mvc.perform(put("/api/v1/me/frameworks").with(authentication(token(MemberRole.CORP, orgId)))
				.contentType(MediaType.APPLICATION_JSON).content("{\"frameworkCodes\":[\"TNFD\"]}"))
				.andExpect(status().isOk());

		// 검증(Then): 기업의 선택에서는 GRI101 이 빠진다
		assertThat(저장된_코드(orgId)).containsExactly("TNFD");
		// 검증(Then): 예전 스냅샷의 기준 · 상태 · 고정 데이터 · 파일 위치 · 끝난 시각은 하나도 바뀌지 않는다
		assertThat(스냅샷(snapshotId)).isEqualTo(before);
		// 검증(Then): 선택에서 빼도 기준표(framework)의 GRI101 정의는 그대로 남는다
		assertThat(jdbc.queryForObject("select count(*) from framework where code = 'GRI101'", Integer.class))
				.isEqualTo(1);
	}

	/** 시험 기업 한 곳을 만들고 번호를 돌려준다. */
	private long 새_기업을_만든다() {
		Long id = jdbc.queryForObject(
				"insert into organization (name, plan, contract_status) values (?, 'FREE', 'ACTIVE') returning id",
				Long.class, "it-" + UUID.randomUUID());
		orgIds.add(id);
		return id;
	}

	/** 지금 어떤 기업에도 쓰이지 않은 기업 번호. */
	private long 없는_기업_번호() {
		return jdbc.queryForObject("select coalesce(max(id), 0) + 1000 from organization", Long.class);
	}

	/** 그 역할 · 소속 기업으로 로그인한 것처럼 흉내 내는 인증 토큰. 회원 번호는 이 API 가 쓰지 않으므로 임의 값이다. */
	private ActorAuthenticationToken token(MemberRole role, Long org) {
		Jwt jwt = Jwt.withTokenValue("org-framework-test-" + role).header("alg", "none").subject("1").build();
		return new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())),
				new Actor(1L, role, org));
	}

	/** 기업에 저장된 공시 기준 코드들. */
	private List<String> 저장된_코드(long org) {
		return jdbc.queryForList("select framework_code from org_framework where org_id = ?", String.class, org);
	}

	/** 받은 코드들을 기준표의 정렬 순서(sort, 같으면 코드)대로 놓는다. */
	private List<String> 정렬_순서대로(String... codes) {
		String marks = String.join(", ", Collections.nCopies(codes.length, "?"));
		return jdbc.queryForList("select code from framework where code in (" + marks + ") order by sort, code",
				String.class, (Object[]) codes);
	}

	/** 스냅샷 한 건의 보존해야 할 칸들. */
	private Map<String, Object> 스냅샷(long id) {
		return jdbc.queryForMap("""
				select org_id, framework_code, format, status, data::text as data, file_path, created_at, finished_at
				from report_snapshot where id = ?""", id);
	}

	/** 실제 DB 교체 뒤, 지정한 시험 기업에만 예외를 내어 서비스 트랜잭션의 롤백을 확인한다. */
	@TestConfiguration
	static class RollbackFailureConfig {

		@Bean
		static BeanPostProcessor orgFrameworkRepositoryFailure() {
			return new BeanPostProcessor() {
				@Override
				public Object postProcessAfterInitialization(Object bean, String beanName) {
					if (!(bean instanceof OrgFrameworkRepository)) {
						return bean;
					}
					return Proxy.newProxyInstance(OrgFrameworkRepository.class.getClassLoader(),
							new Class<?>[] { OrgFrameworkRepository.class }, (proxy, method, args) -> {
								Object result;
								try {
									// 실제 replaceAll의 삭제·삽입·flush가 먼저 수행되어야 한다.
									result = method.invoke(bean, args);
								} catch (InvocationTargetException e) {
									throw e.getCause();
								}
								Long failingOrg = rollbackFailureOrg;
								if (failingOrg != null && method.getName().equals("replaceAll")
										&& failingOrg.equals(args[0])) {
									replacementCompletedBeforeFailure = true;
									throw new DataIntegrityViolationException("시험용 공시 기준 저장 실패");
								}
								return result;
							});
				}
			};
		}
	}
}
