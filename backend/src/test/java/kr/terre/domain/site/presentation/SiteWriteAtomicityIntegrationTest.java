package kr.terre.domain.site.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** 테스트 트랜잭션 없이 응답 실패 뒤에도 실제 DB에 저장이 남는지 확인한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class SiteWriteAtomicityIntegrationTest {

	private static final Path COMPANY_DIR = Path.of("build", "site-atomicity-it-" + UUID.randomUUID(), "empty");
	private static final String REQUEST = """
			{"name":"변경된 합성 사업장","lat":37.6,"lng":127.1,"areaHa":12.34,
			 "activityNote":"변경된 활동","processText":"변경된 공정",
			 "scaleM2":500.50,"materialText":"변경된 원료"}
			""";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@MockitoBean OrganizationService organizations;

	private long orgId;
	private ActorAuthenticationToken token;

	@DynamicPropertySource
	static void excludeCompanyFiles(DynamicPropertyRegistry properties) {
		properties.add("terre.company-dir", () -> COMPANY_DIR.toAbsolutePath().toString());
	}

	@BeforeEach
	void 합성_기업을_만들고_기업명_조회_실패를_준비한다() {
		orgId = jdbc.queryForObject("insert into organization (name, plan, contract_status) values (?, ?, ?) returning id",
				Long.class, "합성 저장 원자성 시험 기업 " + UUID.randomUUID(), "FREE", "ACTIVE");
		Jwt jwt = Jwt.withTokenValue("site-atomicity-test").header("alg", "none").subject("1").build();
		token = new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CORP")),
				new Actor(1L, MemberRole.CORP, orgId));
		given(organizations.nameOf(orgId))
				.willThrow(new DataAccessResourceFailureException("합성 기업명 조회 실패"));
	}

	@AfterEach
	void 이_테스트의_사업장과_기업만_삭제한다() {
		jdbc.update("delete from site where org_id = ?", orgId);
		jdbc.update("delete from organization where id = ?", orgId);
	}

	@Test
	void 등록_응답의_기업명_조회가_실패하면_사업장이_DB에_남지_않는다() throws Exception {
		mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(REQUEST))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

		assertThat(jdbc.queryForObject("select count(*) from site where org_id = ?", Integer.class, orgId))
				.as("실패한 등록 요청은 실제 커밋된 사업장을 남기지 않는다").isZero();
	}

	@Test
	void 수정_응답의_기업명_조회가_실패하면_기존_DB행과_입력_버전을_보존한다() throws Exception {
		long siteId = jdbc.queryForObject("""
				insert into site (org_id, name, geom, area_ha, activity_note, process_text, scale_m2, material_text,
				                  location_level, priority_first, priority_check, priority_ref)
				values (?, ?, ST_SetSRID(ST_MakePoint(127.0, 37.5), 4326), 1.23, ?, ?, ?, ?, 'L1', 1, 2, 3)
				returning id
				""", Long.class, orgId, "기존 합성 사업장", "기존 활동", "기존 공정", new BigDecimal("100.00"), "기존 원료");
		Map<String, Object> before = siteRow(siteId);

		mvc.perform(put("/api/v1/sites/{id}", siteId).with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(REQUEST))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

		assertThat(siteRow(siteId)).as("실패한 수정 요청은 이름·면적·입력 버전과 기존 진단 값을 바꾸지 않는다")
				.isEqualTo(before);
	}

	private Map<String, Object> siteRow(long siteId) {
		return jdbc.queryForMap("""
				select org_id, name, ST_AsEWKT(geom) as geom, ST_AsEWKT(boundary) as boundary,
				       industry_code, energy_source, area_ha, activity_note, process_text, scale_m2, material_text,
				       input_revision, location_level, priority_first, priority_check, priority_ref, created_at, deleted_at
				from site where id = ?
				""", siteId);
	}
}
