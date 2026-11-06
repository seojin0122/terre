package kr.terre.domain.site.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** 합성 기준값으로 실제 권한 검사·HTTP·JPA·DB의 발전원 저장 규칙을 확인하고 모든 행을 롤백한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Transactional
class SiteEnergySourceIntegrationTest {

	private static final Path COMPANY_DIR = Path.of("build", "site-energy-it-" + UUID.randomUUID(), "empty");

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired EntityManager em;
	@Autowired ObjectMapper mapper;

	private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
	private final String selectedEnergy = "S" + suffix;
	private final String autoEnergy = "A" + suffix;
	private final String missingEnergy = "M" + suffix;
	private long orgId;
	private ActorAuthenticationToken token;

	@DynamicPropertySource
	static void excludeCompanyFiles(DynamicPropertyRegistry properties) {
		// 매번 새 경로를 써서 시작 시 실제 대조표를 읽지 않는다.
		properties.add("terre.company-dir", () -> COMPANY_DIR.toAbsolutePath().toString());
	}

	@BeforeEach
	void 합성_기업과_업종과_발전원을_준비한다() {
		orgId = jdbc.queryForObject("insert into organization (name, plan, contract_status) values (?, ?, ?) returning id",
				Long.class, "합성 회귀 시험 기업 " + suffix, "FREE", "ACTIVE");
		jdbc.update("insert into energy_source (code, name, sort) values (?, ?, ?)", selectedEnergy, "합성 선택 발전원", 1);
		jdbc.update("insert into energy_source (code, name, sort) values (?, ?, ?)", autoEnergy, "합성 자동 발전원", 2);
		for (String mode : List.of("select", "none", "auto")) {
			jdbc.update("insert into industry (code, name, scheme, energy_mode, energy_source) values (?, ?, ?, ?, ?)",
					industryCode(mode), "합성 " + mode + " 업종", "KSIC", mode, "auto".equals(mode) ? autoEnergy : null);
		}
		Jwt jwt = Jwt.withTokenValue("site-energy-test").header("alg", "none").subject("1").build();
		token = new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CORP")),
				new Actor(1L, MemberRole.CORP, orgId));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"select", "none", "auto"})
	void 업종별_발전원과_처리방식을_등록과_재조회와_목록에서_유지한다(String mode) throws Exception {
		String expectedEnergy = "select".equals(mode) ? selectedEnergy : null;
		MvcResult created = mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("합성 사업장", industryCode(mode), selectedEnergy)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.energySource").value(equalTo(expectedEnergy)))
				.andExpect(jsonPath("$.energyMode").value(equalTo(mode)))
				.andReturn();
		long siteId = idOf(created);

		assertReloadedEnergy(siteId, expectedEnergy, mode);
		assertThat(jdbc.queryForObject("select energy_source from industry where code = ?", String.class, industryCode("auto")))
				.as("자동 발전원은 업종 표에만 유지한다").isEqualTo(autoEnergy);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"select", "none", "auto"})
	void 업종을_변경하면_수정과_재조회와_목록에서_업종별_발전원_규칙을_따른다(String mode) throws Exception {
		String expectedEnergy = "select".equals(mode) ? selectedEnergy : null;
		long siteId = createSelectSite();
		assertReloadedEnergy(siteId, selectedEnergy, "select");

		mvc.perform(put("/api/v1/sites/{id}", siteId).with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("합성 사업장", industryCode(mode), selectedEnergy)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.energySource").value(equalTo(expectedEnergy)))
				.andExpect(jsonPath("$.energyMode").value(equalTo(mode)));

		assertReloadedEnergy(siteId, expectedEnergy, mode);
		assertThat(jdbc.queryForObject("select industry_code from site where id = ?", String.class, siteId))
				.isEqualTo(industryCode(mode));
		assertThat(jdbc.queryForObject("select energy_source from industry where code = ?", String.class, industryCode("auto")))
				.isEqualTo(autoEnergy);
	}

	@Test
	void select_업종은_발전원을_아직_고르지_않아도_등록과_수정과_조회에_select를_응답한다() throws Exception {
		MvcResult created = mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("합성 사업장", industryCode("select"), null)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.energySource").value(nullValue()))
				.andExpect(jsonPath("$.energyMode").value("select"))
				.andReturn();
		long siteId = idOf(created);
		assertReloadedEnergy(siteId, null, "select");

		mvc.perform(put("/api/v1/sites/{id}", siteId).with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("이름 변경", industryCode("select"), null)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.energySource").value(nullValue()))
				.andExpect(jsonPath("$.energyMode").value("select"));
		assertReloadedEnergy(siteId, null, "select");
	}

	@Test
	void 상세_응답으로_프런트가_이름만_수정해도_선택_발전원과_입력_버전을_유지한다() throws Exception {
		long siteId = createSelectSite();
		em.flush();
		em.clear();
		MvcResult loaded = mvc.perform(get("/api/v1/sites/{id}", siteId).with(authentication(token)))
				.andExpect(status().isOk()).andReturn();
		var detail = mapper.readTree(loaded.getResponse().getContentAsByteArray());
		long revision = jdbc.queryForObject("select input_revision from site where id = ?", Long.class, siteId);

		// 현재 화면처럼 조회한 처리방식이 select일 때만 기존 발전원을 다시 보낸다.
		String mode = detail.path("energyMode").isNull() ? null : detail.path("energyMode").asString();
		String energyToSend = "select".equals(mode) ? detail.path("energySource").asString() : null;
		MvcResult updated = mvc.perform(put("/api/v1/sites/{id}", siteId).with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON)
				.content(body("이름만 변경한 합성 사업장", detail.path("industryCode").asString(), energyToSend)))
				.andExpect(status().isOk()).andReturn();

		em.flush();
		em.clear();
		MvcResult reloaded = mvc.perform(get("/api/v1/sites/{id}", siteId).with(authentication(token)))
				.andExpect(status().isOk()).andReturn();
		var saved = mapper.readTree(reloaded.getResponse().getContentAsByteArray());
		assertAll(
				() -> assertThat(saved.path("energySource")).as("이름 변경 뒤 상세의 선택 발전원")
						.isEqualTo(mapper.valueToTree(selectedEnergy)),
				() -> assertThat(jdbc.queryForObject("select energy_source from site where id = ?", String.class, siteId))
						.as("이름 변경 뒤 DB의 선택 발전원").isEqualTo(selectedEnergy),
				() -> assertThat(jdbc.queryForObject("select input_revision from site where id = ?", Long.class, siteId))
						.as("진단 입력이 같으면 입력 버전도 같다").isEqualTo(revision),
				() -> assertThat(saved.path("name").asString()).isEqualTo("이름만 변경한 합성 사업장"),
				() -> assertThat(saved.path("energyMode")).isEqualTo(mapper.valueToTree("select")),
				() -> jsonPath("$.energyMode").value("select").match(updated));
	}

	@Test
	void select_업종에_없는_발전원을_등록하면_400이고_DB에_사업장이_남지_않는다() throws Exception {
		mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("합성 사업장", industryCode("select"), missingEnergy)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		em.flush();
		assertThat(jdbc.queryForObject("select count(*) from site where org_id = ?", Integer.class, orgId)).isZero();
	}

	@Test
	void select_업종에_없는_발전원으로_수정하면_400이고_DB와_재조회_결과를_보존한다() throws Exception {
		long siteId = createSelectSite();
		assertReloadedEnergy(siteId, selectedEnergy, "select");
		Map<String, Object> before = siteRow(siteId);

		mvc.perform(put("/api/v1/sites/{id}", siteId).with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("변경되면 안 되는 이름", industryCode("select"), missingEnergy)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		assertReloadedEnergy(siteId, selectedEnergy, "select");
		assertThat(siteRow(siteId)).isEqualTo(before);
		mvc.perform(get("/api/v1/sites/{id}", siteId).with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("합성 사업장"));
	}

	private long createSelectSite() throws Exception {
		MvcResult result = mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("합성 사업장", industryCode("select"), selectedEnergy)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.energySource").value(selectedEnergy))
				.andReturn();
		return idOf(result);
	}

	private void assertReloadedEnergy(long siteId, String expectedEnergy, String expectedMode) throws Exception {
		// 저장 후 캐시를 비워 GET이 실제 DB에서 다시 읽도록 한다.
		em.flush();
		em.clear();
		mvc.perform(get("/api/v1/sites/{id}", siteId).with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.energySource").value(equalTo(expectedEnergy)))
				.andExpect(jsonPath("$.energyMode").value(equalTo(expectedMode)));
		mvc.perform(get("/api/v1/sites").with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].id").value(siteId))
				.andExpect(jsonPath("$[0].energySource").value(equalTo(expectedEnergy)))
				.andExpect(jsonPath("$[0].energyMode").value(equalTo(expectedMode)));
		assertThat(jdbc.queryForObject("select energy_source from site where id = ?", String.class, siteId))
				.isEqualTo(expectedEnergy);
	}

	private Map<String, Object> siteRow(long siteId) {
		return jdbc.queryForMap("""
				select name, industry_code, energy_source, ST_AsEWKT(geom) as geom, area_ha,
				       activity_note, process_text, scale_text, material_text, input_revision
				from site where id = ?
				""", siteId);
	}

	private String body(String name, String industryCode, String energySource) {
		Map<String, Object> request = new LinkedHashMap<>();
		request.put("name", name);
		request.put("lat", 37.5);
		request.put("lng", 127.0);
		request.put("industryCode", industryCode);
		request.put("energySource", energySource);
		return mapper.writeValueAsString(request);
	}

	private long idOf(MvcResult result) {
		return mapper.readTree(result.getResponse().getContentAsByteArray()).path("id").asLong();
	}

	private String industryCode(String mode) {
		return mode == null ? null : "SITE_IT_" + mode + "_" + suffix;
	}
}
