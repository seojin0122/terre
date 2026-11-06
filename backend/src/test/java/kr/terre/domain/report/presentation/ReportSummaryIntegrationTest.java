package kr.terre.domain.report.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * GET /report/summary(대응률 · 근거 3분류 비율, #84)를 실제 DB 로 확인한다. 이 테스트만의 공시 기준(framework)을
 * 새로 만들어, 마이그레이션이 미리 채워 둔 TNFD 등 실제 지표·근거와 섞이지 않게 한다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class ReportSummaryIntegrationTest {

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper mapper;

	private final List<Long> orgIds = new ArrayList<>();
	private final List<Long> memberIds = new ArrayList<>();
	private final List<Long> siteIds = new ArrayList<>();
	private final List<Long> indicatorIds = new ArrayList<>();
	private String framework;

	private long orgA;
	private ActorAuthenticationToken corpA;
	private long siteA;
	// 근거항목 3개: 기업 입력 글(CORP_INPUT) · 기업 입력 숫자(CORP_INPUT) · 진단 자동(SECURED)
	private long textItem;
	private long numberItem;
	private long diagItem;

	@BeforeEach
	void 공시_기준과_근거항목을_준비한다() {
		framework = 새_공시기준();
		orgA = 새_기업();
		corpA = token(MemberRole.CORP, 새_회원(orgA, "CORP"), orgA);
		siteA = 새_사업장(orgA);
		textItem = 새_근거항목("corp", "text", "CORP_INPUT");
		numberItem = 새_근거항목("corp", "number", "CORP_INPUT");
		diagItem = 새_근거항목("diag", "auto", "SECURED");
	}

	@AfterEach
	void 만든_행만_지운다() {
		for (Long org : orgIds) {
			jdbc.update("delete from evidence where org_id = ?", org);
			jdbc.update("delete from indicator_explanation where org_id = ?", org);
		}
		for (Long id : indicatorIds) {
			jdbc.update("delete from indicator where id = ?", id);
		}
		jdbc.update("delete from framework where code = ?", framework);
		for (Long id : siteIds) {
			// 자동 근거 시험이 만든 진단 행을 사업장보다 먼저 지운다
			jdbc.update("delete from assessment where site_id = ?", id);
			jdbc.update("delete from site where id = ?", id);
		}
		for (Long id : memberIds) {
			jdbc.update("delete from member where id = ?", id);
		}
		for (Long id : orgIds) {
			jdbc.update("delete from organization where id = ?", id);
		}
	}

	@Test
	void 대응률은_설명완료를_분자에서_빼고_분모에는_넣는다() throws Exception {
		// 전체 3(text·number·diag): 충족 1(text), 설명완료 1(number), 미충족 1(diag) → 대응률 1/3
		evidence(textItem, "{\"valueText\":\"정책 있음\",\"uploadId\":null}").andExpect(status().isOk());
		explanation(numberItem, "{\"kind\":\"NOT_MATERIAL\",\"reason\":\"해당 없음\"}").andExpect(status().isOk());

		JsonNode summary = 요약(null);

		assertThat(summary.path("totalItems").asInt()).isEqualTo(3);
		assertThat(summary.path("met").asInt()).isEqualTo(1);
		assertThat(summary.path("explained").asInt()).isEqualTo(1);
		assertThat(summary.path("unmet").asInt()).isEqualTo(1);
		assertThat(summary.path("responseRate").asDouble()).isCloseTo(1.0 / 3, within(0.0001));
		assertThat(summary.at("/framework/code").asString()).isEqualTo(framework);
	}

	@Test
	void 근거항목이_모두_미충족이어도_대응률은_0이고_null이_아니다() throws Exception {
		JsonNode summary = 요약(null);

		assertThat(summary.path("totalItems").asInt()).isEqualTo(3);
		assertThat(summary.path("met").asInt()).isZero();
		assertThat(summary.path("responseRate").asDouble()).isZero();
		assertThat(summary.path("responseRate").isNull()).isFalse();
	}

	@Test
	void 근거_3분류별_개수를_센다() throws Exception {
		JsonNode summary = 요약(null);

		assertThat(summary.at("/evidenceClass/CORP_INPUT").asInt()).isEqualTo(2);
		assertThat(summary.at("/evidenceClass/SECURED").asInt()).isEqualTo(1);
		assertThat(summary.at("/evidenceClass/OBTAINABLE").asInt()).isZero();
	}

	@Test
	void 과거_진단의_자동_근거는_대응률_분자에_포함되지_않는다() throws Exception {
		// 사업장은 아직 한 번도 바뀐 적 없어 input_revision=0 인데, 진단 기록은 다른 번호(999)로 남긴다(과거 진단)
		과거_자동_근거(orgA, siteA, diagItem);

		JsonNode summary = 요약(null);

		assertThat(summary.path("met").asInt()).isZero();
		assertThat(summary.path("unmet").asInt()).isEqualTo(3);
	}

	@Test
	void 사업장으로_좁히면_그_사업장의_현재_자동_근거만으로_충족을_센다() throws Exception {
		// 지금 사업장 입력 번호(0)와 같은 진단 기록을 남긴다(현재 근거)
		현재_자동_근거(orgA, siteA, diagItem);

		JsonNode wholeCompany = 요약(null);
		JsonNode scopedToSite = 요약(siteA);

		assertThat(wholeCompany.path("met").asInt()).isEqualTo(1);
		assertThat(scopedToSite.path("met").asInt()).isEqualTo(1);
		assertThat(scopedToSite.at("/framework/code").asString()).isEqualTo(framework);
	}

	@Test
	void 설명_사유만_저장해도_마지막_변경_시각이_나온다() throws Exception {
		// 근거는 하나도 없고, 기업 입력 근거항목에 못 채운 이유만 저장한다(MR !123 리뷰 1번 재현 경로)
		explanation(numberItem, "{\"kind\":\"NOT_MATERIAL\",\"reason\":\"해당 없음\"}").andExpect(status().isOk());

		JsonNode summary = 요약(null);

		// 설명 완료 1건이 세어지고, 그 사유를 저장한 시각이 마지막 변경 시각으로 나와야 한다(null 이면 안 된다)
		assertThat(summary.path("explained").asInt()).isEqualTo(1);
		assertThat(summary.path("updatedAt").isNull()).isFalse();
	}

	@Test
	void 과거_진단의_자동_근거만_있으면_마지막_변경_시각은_null이다() throws Exception {
		// 사업장 입력이 바뀌어 만료된 진단 근거만 남아 있다(MR !123 리뷰 2번 재현 경로)
		과거_자동_근거(orgA, siteA, diagItem);

		// 기업 전체 · 그 사업장으로 좁힌 요약 모두 보이는 근거 · 사유가 없으므로 null 이다
		assertThat(요약(null).path("updatedAt").isNull()).isTrue();
		assertThat(요약(siteA).path("updatedAt").isNull()).isTrue();
	}

	@Test
	void 없는_공시_기준은_404다() throws Exception {
		mvc.perform(get("/api/v1/report/summary").param("framework", "IT84-NONE").with(authentication(corpA)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("FRAMEWORK_NOT_FOUND"));
	}

	@Test
	void 다른_기업_사업장으로_좁히면_404다() throws Exception {
		long otherOrg = 새_기업();
		long otherSite = 새_사업장(otherOrg);

		mvc.perform(get("/api/v1/report/summary").param("framework", framework)
				.param("site", String.valueOf(otherSite)).with(authentication(corpA)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("SITE_NOT_FOUND"));
	}

	// ── 도우미 ───────────────────────────────────────────────

	private ResultActions evidence(long item, String body) throws Exception {
		return mvc.perform(put("/api/v1/report/items/{id}/evidence", item).with(authentication(corpA))
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions explanation(long item, String body) throws Exception {
		return mvc.perform(put("/api/v1/report/items/{id}/explanation", item).with(authentication(corpA))
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	/** GET /report/summary 를 불러 응답을 돌려준다. site 를 주면 그 사업장으로 좁힌다. */
	private JsonNode 요약(Long site) throws Exception {
		var request = get("/api/v1/report/summary").param("framework", framework).with(authentication(corpA));
		if (site != null) {
			request.param("site", String.valueOf(site));
		}
		String body = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return mapper.readTree(body);
	}

	private long 새_기업() {
		Long id = jdbc.queryForObject(
				"insert into organization (name, plan, contract_status) values (?, 'FREE', 'ACTIVE') returning id",
				Long.class, "it-" + UUID.randomUUID());
		orgIds.add(id);
		return id;
	}

	private long 새_회원(Long org, String role) {
		Long id = jdbc.queryForObject("insert into member (org_id, email, password_hash, name, role, status) "
				+ "values (?, ?, 'x', 'it-user', ?, 'ACTIVE') returning id", Long.class, org,
				UUID.randomUUID() + "@it.test", role);
		memberIds.add(id);
		return id;
	}

	private long 새_사업장(long org) {
		Long id = jdbc.queryForObject("insert into site (org_id, name, geom) "
				+ "values (?, '시험 사업장', ST_SetSRID(ST_MakePoint(127, 37), 4326)) returning id", Long.class, org);
		siteIds.add(id);
		return id;
	}

	private String 새_공시기준() {
		String code = "IT84-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		jdbc.update("insert into framework (code, name, sort) values (?, '시험 공시 기준', 9999)", code);
		return code;
	}

	private long 새_근거항목(String rule, String inputType, String evidenceClass) {
		Long id = jdbc.queryForObject("""
				insert into indicator (framework_code, code, name, evidence_rule, input_type, evidence_class, sort,
				                       active, site_scoped)
				values (?, ?, '시험 근거항목', ?, ?, ?, 9999, true, false) returning id""", Long.class,
				framework, "IT84-" + UUID.randomUUID().toString().substring(0, 8), rule, inputType, evidenceClass);
		indicatorIds.add(id);
		return id;
	}

	private ActorAuthenticationToken token(MemberRole role, long memberId, Long org) {
		Jwt jwt = Jwt.withTokenValue("report-summary-test-" + memberId).header("alg", "none")
				.subject(String.valueOf(memberId)).build();
		return new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())),
				new Actor(memberId, role, org));
	}

	/** 과거 진단(지금 사업장 입력 번호와 다른 site_input_revision)이 남긴 자동 근거 한 줄. 보고서가 "과거 근거"로 걸러야 한다. */
	private void 과거_자동_근거(long org, long site, long item) {
		Long assessment = jdbc.queryForObject("""
				insert into assessment (site_id, table_versions, radius_m, summary, input, spatial,
				                        site_input_revision, result_snapshot)
				values (?, '{}'::jsonb, '{1000}', '{}'::jsonb, '{}'::jsonb, '{}'::jsonb, 999, '{}'::jsonb)
				returning id""", Long.class, site);
		jdbc.update("""
				insert into evidence (org_id, site_id, indicator_id, value_text, source_kind, source_label, confidence,
				                      verification, class, updated_at, assessment_id, origin_key)
				values (?, ?, ?, '과거 진단 문장', 'DIAG', '사업장 진단', 'MEDIUM', 'PREDICTED', 'SECURED', now(), ?,
				        'assessment')""", org, site, item, assessment);
	}

	/** 지금 사업장 입력 번호로 한 진단이 남긴 자동 근거 한 줄(현재 근거). 보고서가 충족으로 세야 한다. */
	private void 현재_자동_근거(long org, long site, long item) {
		Long assessment = jdbc.queryForObject("""
				insert into assessment (site_id, table_versions, radius_m, summary, input, spatial,
				                        site_input_revision, result_snapshot)
				select id, '{}'::jsonb, '{1000}', '{}'::jsonb, '{}'::jsonb, '{}'::jsonb, input_revision, '{}'::jsonb
				from site where id = ? returning id""", Long.class, site);
		jdbc.update("""
				insert into evidence (org_id, site_id, indicator_id, value_text, source_kind, source_label, confidence,
				                      verification, class, updated_at, assessment_id, origin_key)
				values (?, ?, ?, '현재 진단 문장', 'DIAG', '사업장 진단', 'MEDIUM', 'PREDICTED', 'SECURED', now(), ?,
				        'assessment')""", org, site, item, assessment);
	}
}
