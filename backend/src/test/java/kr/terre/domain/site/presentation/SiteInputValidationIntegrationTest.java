package kr.terre.domain.site.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 합성 기업으로 HTTP 입력 검증과 저장값·응답의 면적 정밀도를 확인하고 모든 행을 롤백한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Transactional
class SiteInputValidationIntegrationTest {

	private static final Path COMPANY_DIR = Path.of("build", "site-input-it-" + UUID.randomUUID(), "empty");
	private static final String LARGE_POLYGON = """
			{"type":"Polygon","coordinates":[[[-10,-10],[10,-10],[10,10],[-10,10],[-10,-10]]]}
			""";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired EntityManager em;
	@Autowired ObjectMapper mapper;

	private long orgId;
	private ActorAuthenticationToken token;

	@DynamicPropertySource
	static void excludeCompanyFiles(DynamicPropertyRegistry properties) {
		properties.add("terre.company-dir", () -> COMPANY_DIR.toAbsolutePath().toString());
	}

	@BeforeEach
	void 합성_기업과_기업_담당자를_준비한다() {
		orgId = jdbc.queryForObject("insert into organization (name, plan, contract_status) values (?, ?, ?) returning id",
				Long.class, "합성 입력 검증 기업 " + UUID.randomUUID(), "FREE", "ACTIVE");
		Jwt jwt = Jwt.withTokenValue("site-input-test").header("alg", "none").subject("1").build();
		token = new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CORP")),
				new Actor(1L, MemberRole.CORP, orgId));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidInputs")
	void 잘못된_입력은_등록과_수정에서_400이고_DB를_바꾸지_않는다(String label, BigDecimal area, String boundary)
			throws Exception {
		assertRejectedRequests(area, boundary);
	}

	static Stream<Arguments> invalidInputs() {
		return Stream.of(
				Arguments.of("GeoJSON type 객체", null, "{\"type\":{}}"),
				Arguments.of("GeoJSON type 배열", null, "{\"type\":[]}"),
				Arguments.of("면적 상한 초과", new BigDecimal("100000000"), null),
				Arguments.of("반올림하면 상한을 넘는 면적", new BigDecimal("99999999.995"), null),
				Arguments.of("음수 면적", new BigDecimal("-0.01"), null));
	}

	@Test
	void 유효한_영역도_계산한_면적이_상한을_넘으면_등록과_수정을_거절한다() throws Exception {
		Boolean valid = jdbc.queryForObject("select ST_IsValid(ST_GeomFromGeoJSON(?))", Boolean.class, LARGE_POLYGON);
		Double area = jdbc.queryForObject("select ST_Area(ST_GeomFromGeoJSON(?)::geography) / 10000.0",
				Double.class, LARGE_POLYGON);
		assertThat(valid).isTrue();
		assertThat(area).isGreaterThan(100000000d);

		assertRejectedRequests(null, LARGE_POLYGON);
	}

	@Test
	void 면적은_반올림한_값을_모든_응답과_DB에서_쓰고_같은_면적의_재전송은_입력_버전을_유지한다() throws Exception {
		MvcResult created = mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("합성 사업장", new BigDecimal("1.234"), null)))
				.andExpect(status().isCreated()).andReturn();
		long siteId = idOf(created);
		assertAreaEverywhere(created, new BigDecimal("1.23"));

		MvcResult updated = mvc.perform(put("/api/v1/sites/{id}", siteId).with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("합성 사업장", new BigDecimal("2.345"), null)))
				.andExpect(status().isOk()).andReturn();
		assertAreaEverywhere(updated, new BigDecimal("2.35"));
		long revision = jdbc.queryForObject("select input_revision from site where id = ?", Long.class, siteId);

		for (String name : List.of("합성 사업장", "이름만 변경한 합성 사업장")) {
			MvcResult repeated = mvc.perform(put("/api/v1/sites/{id}", siteId).with(authentication(token))
					.contentType(MediaType.APPLICATION_JSON).content(body(name, new BigDecimal("2.345"), null)))
					.andExpect(status().isOk()).andReturn();
			assertAreaEverywhere(repeated, new BigDecimal("2.35"));
			assertThat(jdbc.queryForObject("select input_revision from site where id = ?", Long.class, siteId))
					.as("같은 면적과 이름 변경은 진단 입력을 바꾸지 않는다").isEqualTo(revision);
			assertThat(jdbc.queryForObject("select name from site where id = ?", String.class, siteId)).isEqualTo(name);
		}
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"99999999.99", "0"})
	void 최대_면적과_0과_미입력은_등록과_수정에서_허용한다(String value) throws Exception {
		BigDecimal area = value == null ? null : new BigDecimal(value);
		MvcResult created = mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("합성 사업장", area, null)))
				.andExpect(status().isCreated()).andReturn();
		assertAreaEverywhere(created, area);

		MvcResult updated = mvc.perform(put("/api/v1/sites/{id}", idOf(created)).with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("이름 변경", area, null)))
				.andExpect(status().isOk()).andReturn();
		assertAreaEverywhere(updated, area);
	}

	@Test
	void 규모는_제곱미터_숫자로_받아_반올림한_값을_응답과_DB에서_쓰고_범위를_벗어나면_400이다() throws Exception {
		// 등록: 셋째 자리까지 보낸 규모는 둘째 자리로 반올림돼 응답에 나온다
		MvcResult created = mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(bodyWithScale("1250.555")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.scaleM2").value(1250.56)).andReturn();
		long siteId = idOf(created);
		em.flush();
		em.clear();

		// 재조회와 DB: 같은 값이다. 도형 면적(areaHa)과는 다른 값으로 다뤄진다
		mvc.perform(get("/api/v1/sites/{id}", siteId).with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.scaleM2").value(1250.56))
				.andExpect(jsonPath("$.areaHa").doesNotExist());
		assertThat(jdbc.queryForObject("select scale_m2 from site where id = ?", BigDecimal.class, siteId))
				.isEqualByComparingTo("1250.56");

		// 범위 밖(음수, 상한 초과)은 등록도 수정도 400 이다
		for (String invalid : List.of("-1", "1000000000000")) {
			mvc.perform(post("/api/v1/sites").with(authentication(token))
					.contentType(MediaType.APPLICATION_JSON).content(bodyWithScale(invalid)))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
			mvc.perform(put("/api/v1/sites/{id}", siteId).with(authentication(token))
					.contentType(MediaType.APPLICATION_JSON).content(bodyWithScale(invalid)))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		}
	}

	private String bodyWithScale(String scaleM2) {
		return "{\"name\":\"합성 사업장\",\"lat\":37.5,\"lng\":127.0,\"scaleM2\":" + scaleM2 + "}";
	}

	private void assertRejectedRequests(BigDecimal area, String boundary) throws Exception {
		mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("저장되면 안 되는 사업장", area, boundary)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		em.flush();
		assertThat(jdbc.queryForObject("select count(*) from site where org_id = ?", Long.class, orgId)).isZero();

		MvcResult created = mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("합성 사업장", new BigDecimal("1.23"), null)))
				.andExpect(status().isCreated()).andReturn();
		long siteId = idOf(created);
		em.flush();
		em.clear();
		Map<String, Object> before = siteRow(siteId);

		mvc.perform(put("/api/v1/sites/{id}", siteId).with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body("변경되면 안 되는 이름", area, boundary)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		em.flush();
		em.clear();
		assertThat(siteRow(siteId)).isEqualTo(before);
		mvc.perform(get("/api/v1/sites/{id}", siteId).with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("합성 사업장"));
	}

	private void assertAreaEverywhere(MvcResult written, BigDecimal expected) throws Exception {
		long siteId = idOf(written);
		assertArea(mapper.readTree(written.getResponse().getContentAsByteArray()).path("areaHa"), expected);
		em.flush();
		em.clear();
		MvcResult detail = mvc.perform(get("/api/v1/sites/{id}", siteId).with(authentication(token)))
				.andExpect(status().isOk()).andReturn();
		assertArea(mapper.readTree(detail.getResponse().getContentAsByteArray()).path("areaHa"), expected);
		MvcResult list = mvc.perform(get("/api/v1/sites").with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].id").value(siteId)).andReturn();
		assertArea(mapper.readTree(list.getResponse().getContentAsByteArray()).path(0).path("areaHa"), expected);
		BigDecimal stored = jdbc.queryForObject("select area_ha from site where id = ?", BigDecimal.class, siteId);
		if (expected == null) {
			assertThat(stored).isNull();
		} else {
			assertThat(stored).isEqualByComparingTo(expected);
		}
	}

	private void assertArea(JsonNode actual, BigDecimal expected) {
		if (expected == null) {
			assertThat(actual.isNull()).isTrue();
		} else {
			assertThat(actual.isNumber()).isTrue();
			assertThat(actual.decimalValue()).isEqualByComparingTo(expected);
		}
	}

	private Map<String, Object> siteRow(long siteId) {
		return jdbc.queryForMap("""
				select name, org_id, industry_code, energy_source, area_ha, ST_AsEWKT(geom) as geom,
				       ST_AsEWKT(boundary) as boundary, activity_note, process_text, scale_m2,
				       material_text, input_revision, deleted_at
				from site where id = ?
				""", siteId);
	}

	private String body(String name, BigDecimal area, String boundary) {
		Map<String, Object> request = new LinkedHashMap<>();
		request.put("name", name);
		request.put("lat", 37.5);
		request.put("lng", 127.0);
		request.put("areaHa", area);
		request.put("boundary", boundary == null ? null : mapper.readTree(boundary));
		return mapper.writeValueAsString(request);
	}

	private long idOf(MvcResult result) {
		return mapper.readTree(result.getResponse().getContentAsByteArray()).path("id").asLong();
	}
}
