package kr.terre.domain.evidence.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import kr.terre.domain.evidence.model.UploadFileType;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 근거 입력(PUT /report/items/{id}/evidence) · 못 채운 이유(PUT /report/items/{id}/explanation) · 첨부(POST /uploads)를
 * 실제 DB 와 임시 업로드 폴더로 확인한다. 저장 실패 시 보존을 실제 트랜잭션으로 봐야 하므로 테스트 트랜잭션으로 감싸지 않고,
 * 이 테스트가 만든 행(기업 · 회원 · 사업장 · 지표와 그 근거 · 설명 · 첨부)만 지운다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class ReportItemInputIntegrationTest {

	// 첨부 파일을 둘 임시 폴더(테스트가 끝나면 지워진다)
	@TempDir
	static Path uploadDir;

	@DynamicPropertySource
	static void 업로드_폴더(DynamicPropertyRegistry registry) {
		registry.add("terre.upload-dir", () -> uploadDir.toString());
	}

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper mapper;

	private final List<Long> orgIds = new ArrayList<>();
	private final List<Long> memberIds = new ArrayList<>();
	private final List<Long> siteIds = new ArrayList<>();
	private final List<Long> indicatorIds = new ArrayList<>();

	// 기업 A(바꿀 기업) · 기업 B(닿으면 안 되는 기업)
	private long orgA;
	private long orgB;
	// 회원(설명의 고친 사람 · 첨부의 올린 사람이 실제 회원이어야 한다)
	private ActorAuthenticationToken corpA;
	private ActorAuthenticationToken corpB;
	private ActorAuthenticationToken consultant;
	private ActorAuthenticationToken admin;
	// 사업장
	private long siteA;
	private long siteB;
	// 근거항목: 글 · 숫자 · 파일(기업 공통), 사업장별 글, 진단으로 채움, 쓰지 않음
	private long textItem;
	private long numberItem;
	private long fileItem;
	private long siteItem;
	private long diagItem;
	private long inactiveItem;

	@BeforeEach
	void 기업_회원_사업장_근거항목을_준비한다() {
		orgA = 새_기업();
		orgB = 새_기업();
		corpA = token(MemberRole.CORP, 새_회원(orgA, "CORP"), orgA);
		corpB = token(MemberRole.CORP, 새_회원(orgB, "CORP"), orgB);
		consultant = token(MemberRole.CONSULTANT, 새_회원(null, "CONSULTANT"), null);
		admin = token(MemberRole.ADMIN, 새_회원(null, "ADMIN"), null);
		siteA = 새_사업장(orgA);
		siteB = 새_사업장(orgB);
		textItem = 새_근거항목("corp", "text", false, true);
		numberItem = 새_근거항목("corp", "number", false, true);
		fileItem = 새_근거항목("corp", "file", false, true);
		siteItem = 새_근거항목("corp", "text", true, true);
		diagItem = 새_근거항목("diag", "auto", false, true);
		inactiveItem = 새_근거항목("corp", "text", false, false);
	}

	@AfterEach
	void 만든_행만_지운다() {
		for (Long org : orgIds) {
			jdbc.update("delete from evidence where org_id = ?", org);
			jdbc.update("delete from indicator_explanation where org_id = ?", org);
			jdbc.update("delete from upload where org_id = ?", org);
		}
		for (Long id : indicatorIds) {
			jdbc.update("delete from indicator where id = ?", id);
		}
		for (Long id : siteIds) {
			// 자동 근거 시험이 만든 진단 행을 사업장보다 먼저 지운다(근거는 위에서 기업 단위로 지웠다)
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

	// ── 근거 입력 ─────────────────────────────────────────────

	@Test
	void 저장된_기업_입력은_과거_분류와_무관하게_목록에서_충족이다() throws Exception {
		evidence(corpA, textItem, "{\"valueText\":\"정책 확인\",\"uploadId\":null}")
				.andExpect(status().isOk());
		evidence(corpA, numberItem, "{\"valueNum\":0,\"unit\":\"m3\",\"uploadId\":null}")
				.andExpect(status().isOk());
		jdbc.update("update evidence set class='CORP_INPUT' where org_id=? and indicator_id in (?,?)",
				orgA, textItem, numberItem);

		var response = mvc.perform(get("/api/v1/report/items").param("framework", "TNFD")
				.with(authentication(corpA))).andExpect(status().isOk()).andReturn().getResponse();
		JsonNode items = mapper.readTree(response.getContentAsString());
		JsonNode text = null;
		JsonNode number = null;
		for (JsonNode item : items) {
			if (item.path("id").asLong() == textItem) text = item;
			if (item.path("id").asLong() == numberItem) number = item;
		}
		assertThat(text).isNotNull();
		assertThat(number).isNotNull();
		assertThat(text.path("status").asString()).isEqualTo("met");
		assertThat(text.at("/evidence/valueText").asString()).isEqualTo("정책 확인");
		assertThat(number.path("status").asString()).isEqualTo("met");
		assertThat(number.at("/evidence/valueNum").asDouble()).isZero();
	}

	@Test
	void 글_근거를_저장하면_검증_전_충족_근거로_한_줄_남고_다시_저장하면_그_줄을_고친다() throws Exception {
		// 실행(When)+검증(Then): 200 과 저장된 근거(직접 입력 · 검증 전 · 충족)
		evidence(corpA, textItem, "{\"valueText\":\" 생물다양성 정책 있음 \",\"valueNum\":null,\"unit\":null,\"uploadId\":null}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(textItem))
				.andExpect(jsonPath("$.evidence.valueText").value("생물다양성 정책 있음"))
				.andExpect(jsonPath("$.evidence.sourceKind").value("MANUAL"))
				.andExpect(jsonPath("$.evidence.verification").value("POTENTIAL"))
				.andExpect(jsonPath("$.evidence.filled").value(true))
				.andExpect(jsonPath("$.explanation").doesNotExist());
		// 검증(Then): DB 에는 기업 공통 · 출처 manual · PREDICTED · SECURED 한 줄
		assertThat(근거(orgA, textItem)).containsEntry("value_text", "생물다양성 정책 있음")
				.containsEntry("verification", "PREDICTED").containsEntry("class", "SECURED")
				.containsEntry("origin_key", "manual").containsEntry("site_id", null);

		// 실행(When): 같은 근거항목에 다시 저장(재저장 · 재조회)
		evidence(corpA, textItem, "{\"valueText\":\"정책 개정\",\"uploadId\":null}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.evidence.valueText").value("정책 개정"));
		// 검증(Then): 줄이 늘지 않고 그 줄이 고쳐진다
		assertThat(jdbc.queryForObject("select count(*) from evidence where org_id = ? and indicator_id = ?",
				Integer.class, orgA, textItem)).isEqualTo(1);
		assertThat(근거(orgA, textItem)).containsEntry("value_text", "정책 개정");
	}

	@Test
	void 숫자_근거항목은_숫자와_단위를_받고_형식이_틀리면_400이며_저장하지_않는다() throws Exception {
		// 실행(When)+검증(Then): 숫자와 단위는 각각 남고 "숫자 단위" 글로도 남는다
		evidence(corpA, numberItem, "{\"valueNum\":1200.5,\"unit\":\"m3\",\"uploadId\":null}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.evidence.valueNum").value(1200.5))
				.andExpect(jsonPath("$.evidence.unit").value("m3"))
				.andExpect(jsonPath("$.evidence.valueText").value("1200.5 m3"));
		assertThat(근거(orgA, numberItem).get("value_num").toString()).isEqualTo("1200.5000");

		// 실행(When)+검증(Then): 형식이 틀리면 400 INVALID_REQUEST 이고 저장된 값은 그대로
		Map<String, String> wrong = Map.of(
				"{\"valueText\":\"많음\",\"uploadId\":null}", "숫자로 적어 주세요. 단위는 숫자 뒤에 붙여 써도 됩니다(예: 1,200 m³).",
				"{\"valueText\":\"12\",\"unit\":\"kg\",\"uploadId\":null}", "단위와 함께 숫자 값을 입력해 주세요.",
				"{\"valueNum\":1.23456,\"uploadId\":null}", "숫자는 정수 14자리 · 소수 4자리까지 적어 주세요.");
		for (Map.Entry<String, String> c : wrong.entrySet()) {
			evidence(corpA, numberItem, c.getKey())
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
					.andExpect(jsonPath("$.message").value(c.getValue()));
		}
		evidence(corpA, textItem, "{\"valueNum\":3,\"uploadId\":null}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("숫자 근거항목에서만 숫자 값을 입력합니다."));
		assertThat(근거(orgA, numberItem)).containsEntry("value_text", "1200.5 m3");
		assertThat(근거_수(orgA, textItem)).isZero();
	}

	@Test
	void 파일_근거항목은_올린_파일을_붙여야_충족이고_첨부만으로는_검증_완료가_되지_않으며_파일을_빼면_다시_미충족이다() throws Exception {
		// 실행(When)+검증(Then): 파일 없이 글만 주면 400 이고 저장하지 않는다
		evidence(corpA, fileItem, "{\"valueText\":\"계획서\",\"uploadId\":null}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("이 근거항목은 근거 파일을 첨부해야 합니다."));
		assertThat(근거_수(orgA, fileItem)).isZero();

		// 실행(When): 파일을 올리고 그 번호로 근거를 저장한다
		long uploadId = 올린_파일_번호(corpA, "계획서.pdf", pdf());
		evidence(corpA, fileItem, "{\"valueText\":\"계획서\",\"uploadId\":" + uploadId + "}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.evidence.uploadId").value(uploadId))
				.andExpect(jsonPath("$.evidence.fileName").value("계획서.pdf"))
				.andExpect(jsonPath("$.evidence.filled").value(true))
				// 검증(Then): 첨부했어도 검증 전(Potential)이다
				.andExpect(jsonPath("$.evidence.verification").value("POTENTIAL"));
		assertThat(근거(orgA, fileItem)).containsEntry("verification", "PREDICTED").containsEntry("class", "SECURED");

		// 실행(When)+검증(Then): 파일 번호를 null 로 다시 저장하면 파일을 떼고 다시 미충족(CORP_INPUT)이다
		evidence(corpA, fileItem, "{\"valueText\":null,\"uploadId\":null}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.evidence.uploadId").doesNotExist())
				.andExpect(jsonPath("$.evidence.filled").value(false));
		assertThat(근거(orgA, fileItem)).containsEntry("upload_id", null).containsEntry("class", "CORP_INPUT");
	}

	// ── 못 채운 이유 ─────────────────────────────────────────

	@Test
	void 못_채운_이유는_종류별_필수_칸이_빠지면_400이고_저장하지_않는다() throws Exception {
		Map<String, String> missing = Map.of(
				"{\"kind\":\"NOT_MATERIAL\",\"reason\":\" \"}", "사유를 적어 주세요.",
				"{\"kind\":\"NOT_MEASURABLE\",\"reason\":\"장비 없음\"}", "측정 불가는 개선 계획도 적어 주세요.",
				"{\"kind\":\"ESTIMATE\",\"method\":\"비율\",\"assumption\":\"동일\"}", "추정값을 적어 주세요.",
				"{\"kind\":\"ESTIMATE\",\"estimateValue\":\"120 t\",\"method\":\"비율\"}", "추정값의 산출 방법과 가정을 각각 적어 주세요.",
				"{\"kind\":\"OTHER\",\"reason\":\"사유\"}", "못 채운 이유의 종류는 해당 없음 · 측정 불가 · 추정값 중에서 골라 주세요.",
				"{\"reason\":\"사유\"}", "못 채운 이유의 종류는 해당 없음 · 측정 불가 · 추정값 중에서 골라 주세요.");
		for (Map.Entry<String, String> c : missing.entrySet()) {
			explanation(corpA, textItem, c.getKey())
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
					.andExpect(jsonPath("$.message").value(c.getValue()));
		}
		assertThat(설명_수(orgA, textItem)).isZero();
	}

	@Test
	void 못_채운_이유를_저장하고_종류를_바꾸면_그_줄을_고치며_이미_넣은_근거는_지우지_않는다() throws Exception {
		// 준비(Given): 이미 넣은 근거 하나
		evidence(corpA, textItem, "{\"valueText\":\"초안\",\"uploadId\":null}").andExpect(status().isOk());

		// 실행(When)+검증(Then): 측정 불가(사유 · 개선 계획)로 저장한다. 근거는 그대로 같이 보인다
		explanation(corpA, textItem, "{\"kind\":\"NOT_MEASURABLE\",\"reason\":\"장비 없음\",\"plan\":\"내년 도입\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.explanation.kind").value("NOT_MEASURABLE"))
				.andExpect(jsonPath("$.explanation.reason").value("장비 없음"))
				.andExpect(jsonPath("$.explanation.plan").value("내년 도입"))
				.andExpect(jsonPath("$.evidence.valueText").value("초안"));

		// 실행(When)+검증(Then): 추정값으로 바꾸면 같은 줄이 바뀌고, 응답의 사유는 비우고 산출 방법 · 가정을 따로 준다
		explanation(corpA, textItem,
				"{\"kind\":\"ESTIMATE\",\"estimateValue\":\"약 120 t\",\"method\":\"전년 대비\",\"assumption\":\"생산량 동일\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.explanation.kind").value("ESTIMATE"))
				.andExpect(jsonPath("$.explanation.reason").doesNotExist())
				.andExpect(jsonPath("$.explanation.estimateValue").value("약 120 t"))
				.andExpect(jsonPath("$.explanation.method").value("전년 대비"))
				.andExpect(jsonPath("$.explanation.assumption").value("생산량 동일"));
		assertThat(설명_수(orgA, textItem)).isEqualTo(1);
		assertThat(설명(orgA, textItem)).containsEntry("kind", "ESTIMATE")
				.containsEntry("reason", "산출 방법: 전년 대비\n가정: 생산량 동일")
				.containsEntry("estimate_value", "약 120 t");
		// 검증(Then): 추정값을 적어도 근거 신뢰도는 검증 전 그대로이고 근거는 지워지지 않는다
		assertThat(근거(orgA, textItem)).containsEntry("value_text", "초안").containsEntry("verification", "PREDICTED");
	}

	// ── 다른 기업 · 권한 · 대상 ───────────────────────────────

	@Test
	void 다른_기업의_자료에는_닿지_않는다() throws Exception {
		// 준비(Given): 기업 B 가 올린 파일과 B 의 근거
		long uploadB = 올린_파일_번호(corpB, "b.pdf", pdf());
		evidence(corpB, textItem, "{\"valueText\":\"B 의 근거\",\"uploadId\":null}").andExpect(status().isOk());

		// 실행(When)+검증(Then): 기업 A 담당자가 org=B 를 주어도 A 에 저장되고 B 는 그대로다
		mvc.perform(put("/api/v1/report/items/{id}/evidence", textItem).param("org", String.valueOf(orgB))
				.with(authentication(corpA)).contentType(MediaType.APPLICATION_JSON)
				.content("{\"valueText\":\"A 의 근거\",\"uploadId\":null}"))
				.andExpect(status().isOk());
		assertThat(근거(orgA, textItem)).containsEntry("value_text", "A 의 근거");
		assertThat(근거(orgB, textItem)).containsEntry("value_text", "B 의 근거");
		// 실행(When)+검증(Then): B 가 올린 파일 번호를 A 의 근거에 붙이면 400 이고 A 의 근거는 그대로다
		evidence(corpA, textItem, "{\"valueText\":\"A 의 근거\",\"uploadId\":" + uploadB + "}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("첨부한 파일을 찾을 수 없습니다. 파일을 다시 골라 주세요."));
		assertThat(근거(orgA, textItem)).containsEntry("upload_id", null);
		// 실행(When)+검증(Then): B 의 사업장에 사업장별 근거 · 설명을 적으면 404 SITE_NOT_FOUND
		evidence(corpA, siteItem, siteB, "{\"valueText\":\"x\",\"uploadId\":null}")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("SITE_NOT_FOUND"));
		mvc.perform(put("/api/v1/report/items/{id}/explanation", siteItem).param("site", String.valueOf(siteB))
				.with(authentication(corpA)).contentType(MediaType.APPLICATION_JSON)
				.content("{\"kind\":\"NOT_MATERIAL\",\"reason\":\"x\"}"))
				.andExpect(status().isNotFound());
		assertThat(근거_수(orgB, siteItem) + 설명_수(orgB, siteItem) + 근거_수(orgA, siteItem)).isZero();
	}

	@Test
	void 근거_입력은_기업_담당자와_관리자만_하고_못_채운_이유는_직원도_고른_기업에_적으며_로그인하지_않으면_401이다() throws Exception {
		String body = "{\"valueText\":\"x\",\"uploadId\":null}";
		String reason = "{\"kind\":\"NOT_MATERIAL\",\"reason\":\"보호지역 없음\"}";
		// 실행(When)+검증(Then): 컨설턴트의 근거 입력은 403
		evidence(consultant, textItem, orgA, null, body)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"))
				.andExpect(jsonPath("$.message").value("기업 담당자만 근거를 입력할 수 있습니다."));
		assertThat(근거_수(orgA, textItem)).isZero();
		// 실행(When)+검증(Then): 관리자는 고른 기업에 근거를 넣는다
		evidence(admin, textItem, orgA, null, body).andExpect(status().isOk());
		assertThat(근거_수(orgA, textItem)).isEqualTo(1);
		// 실행(When)+검증(Then): 컨설턴트는 고른 기업에 못 채운 이유를 적고, 고친 사람으로 남는다
		mvc.perform(put("/api/v1/report/items/{id}/explanation", textItem).param("org", String.valueOf(orgA))
				.with(authentication(consultant)).contentType(MediaType.APPLICATION_JSON).content(reason))
				.andExpect(status().isOk());
		assertThat(설명(orgA, textItem)).containsEntry("updated_by", consultantId());
		// 실행(When)+검증(Then): 직원이 기업을 고르지 않았거나 없는 기업이면 400
		mvc.perform(put("/api/v1/report/items/{id}/explanation", textItem).with(authentication(consultant))
				.contentType(MediaType.APPLICATION_JSON).content(reason))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("기업을 먼저 골라 주세요."));
		evidence(admin, textItem, 없는_기업_번호(), null, body).andExpect(status().isBadRequest());
		// 실행(When)+검증(Then): 로그인하지 않으면 401
		mvc.perform(put("/api/v1/report/items/{id}/evidence", textItem).contentType(MediaType.APPLICATION_JSON)
				.content(body)).andExpect(status().isUnauthorized());
	}

	@Test
	void 없거나_쓰지_않는_근거항목은_404이고_진단으로_채우는_근거항목에는_근거를_넣지_않는다() throws Exception {
		String body = "{\"valueText\":\"x\",\"uploadId\":null}";
		evidence(corpA, 없는_근거항목_번호(), body)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("INDICATOR_NOT_FOUND"));
		evidence(corpA, inactiveItem, body).andExpect(status().isNotFound());
		explanation(corpA, inactiveItem, "{\"kind\":\"NOT_MATERIAL\",\"reason\":\"x\"}").andExpect(status().isNotFound());
		evidence(corpA, diagItem, body)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("이 근거항목은 진단 · 지도 · 모니터링으로 채워집니다. 기업이 직접 입력하지 않습니다."));
		assertThat(근거_수(orgA, diagItem)).isZero();
		// 실행(When)+검증(Then): 진단으로 채우는 근거항목이라도 못 채운 이유는 적을 수 있다
		explanation(corpA, diagItem, "{\"kind\":\"NOT_MATERIAL\",\"reason\":\"해당 공정 없음\"}").andExpect(status().isOk());
	}

	@Test
	void 사업장별_근거항목은_자기_사업장이_있어야_하고_기업_공통_근거항목은_사업장을_받지_않는다() throws Exception {
		String body = "{\"valueText\":\"사업장 정책\",\"uploadId\":null}";
		evidence(corpA, siteItem, body)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("사업장별 근거항목입니다. 사업장을 골라 주세요."));
		evidence(corpA, siteItem, siteA, body)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.siteId").value(siteA));
		assertThat(jdbc.queryForObject("select site_id from evidence where org_id = ? and indicator_id = ?", Long.class,
				orgA, siteItem)).isEqualTo(siteA);
		evidence(corpA, textItem, siteA, body)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("이 근거항목은 사업장 구분 없이 기업 공통으로 적습니다."));
	}

	// ── 자동 지표(map · diag · site)의 기업 공통 못 채운 이유 ─────────────

	private static final String NOT_MATERIAL = "{\"kind\":\"NOT_MATERIAL\",\"reason\":\"합성 공통 사유\"}";
	private static final String NOT_MEASURABLE = "{\"kind\":\"NOT_MEASURABLE\",\"reason\":\"측정 장비 없음\",\"plan\":\"내년 도입\"}";
	private static final String ESTIMATE =
			"{\"kind\":\"ESTIMATE\",\"estimateValue\":\"약 3 ha\",\"method\":\"위성 판독\",\"assumption\":\"변화 없음\"}";

	@Test
	void 자동_지표에_적은_기업_공통_사유는_회사_전체와_단일_사업장_목록에서_설명완료다() throws Exception {
		// 준비(Given): 기업 A 에 사업장 둘, 자동 3규칙 지표 셋, 자동 근거는 아직 없다
		long siteA2 = 새_사업장(orgA);
		long mapItem = 새_근거항목("map", "auto", false, true);
		long siteAutoItem = 새_근거항목("site", "auto", false, true);
		Map<Long, String> kinds = Map.of(mapItem, "NOT_MATERIAL", diagItem, "NOT_MEASURABLE", siteAutoItem, "ESTIMATE");

		// 실행(When)+검증(Then): 사업장 없이 저장하면 200 이고 기업 공통(site_id=NULL) 한 줄, 사업장을 주면 400
		explanation(corpA, mapItem, NOT_MATERIAL).andExpect(status().isOk());
		explanation(corpA, diagItem, NOT_MEASURABLE).andExpect(status().isOk());
		explanation(corpA, siteAutoItem, ESTIMATE).andExpect(status().isOk());
		for (long item : kinds.keySet()) {
			assertThat(설명_수(orgA, item)).isEqualTo(1);
			assertThat(설명_사업장(orgA, item)).isNull();
			mvc.perform(put("/api/v1/report/items/{id}/explanation", item).param("site", String.valueOf(siteA))
					.with(authentication(corpA)).contentType(MediaType.APPLICATION_JSON).content(NOT_MATERIAL))
					.andExpect(status().isBadRequest());
		}

		// 검증(Then): 회사 전체 · 사업장 A · 사업장 A2 목록 모두 설명 완료이고 그 공통 사유를 담는다
		for (Long site : new Long[] {null, siteA, siteA2}) {
			Map<Long, JsonNode> items = 목록(corpA, site, null);
			for (var entry : kinds.entrySet()) {
				JsonNode item = items.get(entry.getKey());
				assertThat(item.path("status").asString()).as("site=%s item=%s", site, entry.getKey())
						.isEqualTo("explained");
				assertThat(item.at("/explanation/kind").asString()).isEqualTo(entry.getValue());
			}
		}
		// 검증(Then): 회사 전체의 사업장별 정보에도 공통 사유가 보이고, 종류별 칸이 살아 있다
		Map<Long, JsonNode> all = 목록(corpA, null, null);
		assertThat(all.get(mapItem).at("/sites/0/status").asString()).isEqualTo("explained");
		assertThat(all.get(mapItem).at("/sites/1/explanation/reason").asString()).isEqualTo("합성 공통 사유");
		assertThat(all.get(diagItem).at("/explanation/plan").asString()).isEqualTo("내년 도입");
		assertThat(all.get(siteAutoItem).at("/explanation/estimateValue").asString()).isEqualTo("약 3 ha");
		// 검증(Then): 설명 완료 필터에 세 지표가 모두 들어간다
		assertThat(목록(corpA, null, "explained")).containsKeys(mapItem, diagItem, siteAutoItem);
	}

	@Test
	void 자동_지표는_사업장이_하나도_없어도_기업_공통_사유가_있으면_설명완료다() throws Exception {
		// 준비(Given): 사업장을 등록하지 않은 기업 C
		long orgC = 새_기업();
		ActorAuthenticationToken corpC = token(MemberRole.CORP, 새_회원(orgC, "CORP"), orgC);

		// 실행(When): 진단 지표에 공통 사유를 저장한다
		explanation(corpC, diagItem, NOT_MATERIAL).andExpect(status().isOk());

		// 검증(Then): 사업장 0개여도 설명 완료이고, 사유가 없는 다른 자동 지표는 미충족이다
		long mapItem = 새_근거항목("map", "auto", false, true);
		Map<Long, JsonNode> items = 목록(corpC, null, null);
		assertThat(items.get(diagItem).path("status").asString()).isEqualTo("explained");
		assertThat(items.get(diagItem).at("/explanation/reason").asString()).isEqualTo("합성 공통 사유");
		assertThat(items.get(mapItem).path("status").asString()).isEqualTo("unmet");
		assertThat(items.get(mapItem).path("explanation").isNull()).isTrue();
	}

	@Test
	void 자동_지표는_유효한_자동_근거로_충족한_범위에서_공통_사유보다_충족이_먼저다() throws Exception {
		// 준비(Given): 사업장 A · A2 중 A 만 진단했고, 공통 사유(측정 불가)도 저장돼 있다
		long siteA2 = 새_사업장(orgA);
		자동_근거(orgA, siteA, diagItem);
		explanation(corpA, diagItem, NOT_MEASURABLE).andExpect(status().isOk());

		// 검증(Then): 일부만 진단 — 회사 전체와 A2 는 설명 완료, A 는 충족(설명은 비운다)
		JsonNode whole = 목록(corpA, null, null).get(diagItem);
		assertThat(whole.path("status").asString()).isEqualTo("explained");
		assertThat(whole.at("/explanation/kind").asString()).isEqualTo("NOT_MEASURABLE");
		assertThat(whole.at("/sites/0/status").asString()).isEqualTo("met");
		assertThat(whole.at("/sites/0/explanation").isNull()).isTrue();
		assertThat(whole.at("/sites/1/status").asString()).isEqualTo("explained");
		JsonNode onlyA = 목록(corpA, siteA, null).get(diagItem);
		assertThat(onlyA.path("status").asString()).isEqualTo("met");
		assertThat(onlyA.path("explanation").isNull()).isTrue();
		assertThat(목록(corpA, siteA2, null).get(diagItem).path("status").asString()).isEqualTo("explained");

		// 실행(When)+검증(Then): 전부 진단하면 회사 전체도 충족이고 공통 사유는 내보내지 않는다
		자동_근거(orgA, siteA2, diagItem);
		JsonNode allDone = 목록(corpA, null, null).get(diagItem);
		assertThat(allDone.path("status").asString()).isEqualTo("met");
		assertThat(allDone.path("explanation").isNull()).isTrue();
		assertThat(목록(corpA, null, "explained")).doesNotContainKey(diagItem);
	}

	// ── 저장 실패 시 보존 ─────────────────────────────────────

	@Test
	void 저장이_실패하면_503이고_전에_저장한_근거와_설명이_그대로_남는다() throws Exception {
		// 준비(Given): 저장해 둔 근거와 설명
		evidence(corpA, textItem, "{\"valueText\":\"처음 값\",\"uploadId\":null}").andExpect(status().isOk());
		explanation(corpA, textItem, "{\"kind\":\"NOT_MATERIAL\",\"reason\":\"처음 사유\"}").andExpect(status().isOk());
		Map<String, Object> evidenceBefore = 근거(orgA, textItem);
		Map<String, Object> explanationBefore = 설명(orgA, textItem);
		// 준비(Given): 기업 A 의 근거 · 설명을 고치는 순간 DB 가 실패하게 하는 시험용 트리거
		String fn = "it_fail_evidence_input_" + orgA;
		jdbc.execute("create function " + fn + "() returns trigger language plpgsql as $$ begin "
				+ "if new.org_id = " + orgA + " then raise exception 'it forced failure'; end if; return new; end $$");
		jdbc.execute("create trigger " + fn + " before update on evidence for each row execute function " + fn + "()");
		jdbc.execute("create trigger " + fn + "_x before update on indicator_explanation for each row execute function "
				+ fn + "()");
		try {
			// 실행(When)+검증(Then): 저장소 실패는 503 SERVICE_UNAVAILABLE
			evidence(corpA, textItem, "{\"valueText\":\"바꾼 값\",\"uploadId\":null}")
					.andExpect(status().isServiceUnavailable())
					.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
			explanation(corpA, textItem, "{\"kind\":\"NOT_MEASURABLE\",\"reason\":\"바꾼 사유\",\"plan\":\"계획\"}")
					.andExpect(status().isServiceUnavailable());
		} finally {
			jdbc.execute("drop trigger if exists " + fn + " on evidence");
			jdbc.execute("drop trigger if exists " + fn + "_x on indicator_explanation");
			jdbc.execute("drop function if exists " + fn + "()");
		}
		// 검증(Then): 전에 저장한 근거와 설명이 하나도 바뀌지 않았다
		assertThat(근거(orgA, textItem)).isEqualTo(evidenceBefore);
		assertThat(설명(orgA, textItem)).isEqualTo(explanationBefore);
	}

	// ── 신뢰도 보존 ───────────────────────────────────────────

	@Test
	void 새_근거는_검증_전이고_파일을_붙여_다시_저장해도_검증_완료가_되지_않는다() throws Exception {
		// 실행(When)+검증(Then): 새 입력은 PREDICTED(응답 POTENTIAL)다
		evidence(corpA, textItem, "{\"valueText\":\"초안\",\"uploadId\":null}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.evidence.verification").value("POTENTIAL"));
		assertThat(근거(orgA, textItem)).containsEntry("verification", "PREDICTED");
		// 실행(When)+검증(Then): 파일을 붙여 다시 저장해도 그대로 PREDICTED 다
		long uploadId = 올린_파일_번호(corpA, "근거.pdf", pdf());
		evidence(corpA, textItem, "{\"valueText\":\"초안\",\"uploadId\":" + uploadId + "}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.evidence.uploadId").value(uploadId))
				.andExpect(jsonPath("$.evidence.verification").value("POTENTIAL"));
		assertThat(근거(orgA, textItem)).containsEntry("verification", "PREDICTED");
	}

	@Test
	void 검증_완료된_근거는_같은_내용이나_다른_내용으로_다시_저장해도_검증_완료를_유지한다() throws Exception {
		// 준비(Given): 저장한 뒤 검증 완료(VERIFIED)가 된 근거
		evidence(corpA, textItem, "{\"valueText\":\"검증된 정책\",\"uploadId\":null}").andExpect(status().isOk());
		검증_완료로_바꾼다(orgA, textItem);

		// 실행(When)+검증(Then): 같은 내용으로 다시 저장해도 VERIFIED 를 유지한다
		evidence(corpA, textItem, "{\"valueText\":\"검증된 정책\",\"uploadId\":null}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.evidence.verification").value("VERIFIED"));
		assertThat(근거(orgA, textItem)).containsEntry("verification", "VERIFIED");

		// 실행(When)+검증(Then): 내용을 바꿔 저장해도 신뢰도는 건드리지 않고 내용만 바뀐다
		evidence(corpA, textItem, "{\"valueText\":\"고친 정책\",\"uploadId\":null}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.evidence.valueText").value("고친 정책"))
				.andExpect(jsonPath("$.evidence.verification").value("VERIFIED"));
		assertThat(근거(orgA, textItem)).containsEntry("value_text", "고친 정책").containsEntry("verification", "VERIFIED");
	}

	@Test
	void 검증_완료된_근거의_저장이_실패하면_내용과_검증_상태가_그대로_남는다() throws Exception {
		// 준비(Given): 검증 완료된 근거와, 기업 A 의 근거를 고치는 순간 실패하게 하는 시험용 트리거
		evidence(corpA, textItem, "{\"valueText\":\"검증된 정책\",\"uploadId\":null}").andExpect(status().isOk());
		검증_완료로_바꾼다(orgA, textItem);
		Map<String, Object> before = 근거(orgA, textItem);
		String fn = "it_fail_verified_" + orgA;
		jdbc.execute("create function " + fn + "() returns trigger language plpgsql as $$ begin "
				+ "if new.org_id = " + orgA + " then raise exception 'it forced failure'; end if; return new; end $$");
		jdbc.execute("create trigger " + fn + " before update on evidence for each row execute function " + fn + "()");
		try {
			// 실행(When)+검증(Then): 저장소 실패는 503 이다
			evidence(corpA, textItem, "{\"valueText\":\"바꾼 값\",\"uploadId\":null}")
					.andExpect(status().isServiceUnavailable());
		} finally {
			jdbc.execute("drop trigger if exists " + fn + " on evidence");
			jdbc.execute("drop function if exists " + fn + "()");
		}
		// 검증(Then): 내용 · 검증 상태 · 고친 시각이 그대로다
		assertThat(근거(orgA, textItem)).isEqualTo(before).containsEntry("verification", "VERIFIED");
	}

	// ── 첨부 파일 ─────────────────────────────────────────────

	@Test
	void 첨부_파일을_올리면_201과_번호를_주고_디스크와_표에_같은_지문으로_남는다() throws Exception {
		byte[] content = pdf();
		String body = upload(corpA, "C:\\내 문서\\근거.pdf", content)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.fileName").value("근거.pdf"))
				.andExpect(jsonPath("$.sizeBytes").value(content.length))
				.andReturn().getResponse().getContentAsString();
		long id = mapper.readTree(body).get("id").asLong();
		Map<String, Object> row = jdbc.queryForMap(
				"select org_id, file_name, mime, size_bytes, storage_path, uploaded_by, sha256 from upload where id = ?", id);
		assertThat(row).containsEntry("org_id", orgA).containsEntry("mime", "application/pdf");
		// 검증(Then): DB 에는 저장소 키(상대 위치)만 남는다. 서버 디스크 경로를 넣지 않는다
		String storageKey = (String) row.get("storage_path");
		assertThat(storageKey).startsWith(orgA + "/");
		assertThat(Path.of(storageKey)).isRelative();
		// 실제 파일은 저장소 폴더에서 키로 찾는다(키 검증과 파일 접근을 섞지 않는다)
		Path stored = uploadDir.toAbsolutePath().normalize().resolve(storageKey);
		assertThat(stored.getParent()).isEqualTo(uploadDir.toAbsolutePath().normalize().resolve(String.valueOf(orgA)));
		assertThat(Files.readAllBytes(stored)).isEqualTo(content);
		assertThat(row.get("sha256")).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)));
	}

	@Test
	void 첨부는_기업_담당자만_하고_빈_파일_400_형식_415_크기_413_파일_칸_없음_400이다() throws Exception {
		upload(consultant, "a.pdf", pdf()).andExpect(status().isForbidden());
		upload(corpA, "a.pdf", new byte[0])
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("빈 파일은 올릴 수 없습니다."));
		upload(corpA, "a.txt", "hello".getBytes())
				.andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value("UPLOAD_TYPE_INVALID"));
		upload(corpA, "가짜.pdf", "PK\3\4zip".getBytes())
				.andExpect(status().isUnsupportedMediaType())
				.andExpect(jsonPath("$.message").value("파일 내용이 확장자와 맞지 않습니다."));
		byte[] big = new byte[Math.toIntExact(UploadFileType.MAX_BYTES + 1)];
		Arrays.fill(big, (byte) 'a');
		upload(corpA, "큰.csv", big)
				.andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("UPLOAD_TOO_LARGE"));
		mvc.perform(multipart("/api/v1/uploads").with(authentication(corpA)))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("올릴 파일을 골라 주세요."));
		// 검증(Then): 거절된 파일은 표에도 디스크에도 남지 않는다
		assertThat(jdbc.queryForObject("select count(*) from upload where org_id = ?", Integer.class, orgA)).isZero();
		assertThat(디스크_파일_수(orgA)).isZero();
	}

	@Test
	void 첨부_파일을_표에_넣다가_실패하면_503이고_디스크에_파일이_남지_않는다() throws Exception {
		String fn = "it_fail_upload_" + orgA;
		jdbc.execute("create function " + fn + "() returns trigger language plpgsql as $$ begin "
				+ "if new.org_id = " + orgA + " then raise exception 'it forced failure'; end if; return new; end $$");
		jdbc.execute("create trigger " + fn + " before insert on upload for each row execute function " + fn + "()");
		try {
			upload(corpA, "근거.pdf", pdf())
					.andExpect(status().isServiceUnavailable())
					.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
		} finally {
			jdbc.execute("drop trigger if exists " + fn + " on upload");
			jdbc.execute("drop function if exists " + fn + "()");
		}
		assertThat(jdbc.queryForObject("select count(*) from upload where org_id = ?", Integer.class, orgA)).isZero();
		assertThat(디스크_파일_수(orgA)).isZero();
	}

	// ── 도우미 ───────────────────────────────────────────────

	private ResultActions evidence(ActorAuthenticationToken who, long item, String body) throws Exception {
		return evidence(who, item, null, null, body);
	}

	private ResultActions evidence(ActorAuthenticationToken who, long item, long site, String body) throws Exception {
		return evidence(who, item, null, site, body);
	}

	private ResultActions evidence(ActorAuthenticationToken who, long item, Long org, Long site, String body)
			throws Exception {
		var request = put("/api/v1/report/items/{id}/evidence", item).with(authentication(who))
				.contentType(MediaType.APPLICATION_JSON).content(body);
		if (org != null) {
			request.param("org", String.valueOf(org));
		}
		if (site != null) {
			request.param("site", String.valueOf(site));
		}
		return mvc.perform(request);
	}

	private ResultActions explanation(ActorAuthenticationToken who, long item, String body) throws Exception {
		return mvc.perform(put("/api/v1/report/items/{id}/explanation", item).with(authentication(who))
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions upload(ActorAuthenticationToken who, String name, byte[] content) throws Exception {
		return mvc.perform(multipart("/api/v1/uploads")
				.file(new MockMultipartFile("file", name, "application/octet-stream", content))
				.with(authentication(who)));
	}

	private long 올린_파일_번호(ActorAuthenticationToken who, String name, byte[] content) throws Exception {
		String body = upload(who, name, content).andExpect(status().isCreated()).andReturn().getResponse()
				.getContentAsString();
		JsonNode node = mapper.readTree(body);
		return node.get("id").asLong();
	}

	private static byte[] pdf() {
		return "%PDF-1.7\n시험용 근거 파일\n".getBytes();
	}

	private long 새_기업() {
		Long id = jdbc.queryForObject(
				"insert into organization (name, plan, contract_status) values (?, 'FREE', 'ACTIVE') returning id",
				Long.class, "it-" + UUID.randomUUID());
		orgIds.add(id);
		return id;
	}

	private long consultantMemberId;

	private long 새_회원(Long org, String role) {
		Long id = jdbc.queryForObject("insert into member (org_id, email, password_hash, name, role, status) "
				+ "values (?, ?, 'x', 'it-user', ?, 'ACTIVE') returning id", Long.class, org,
				UUID.randomUUID() + "@it.test", role);
		memberIds.add(id);
		if ("CONSULTANT".equals(role)) {
			consultantMemberId = id;
		}
		return id;
	}

	private long consultantId() {
		return consultantMemberId;
	}

	private long 새_사업장(long org) {
		Long id = jdbc.queryForObject("insert into site (org_id, name, geom) "
				+ "values (?, '시험 사업장', ST_SetSRID(ST_MakePoint(127, 37), 4326)) returning id", Long.class, org);
		siteIds.add(id);
		return id;
	}

	private long 새_근거항목(String rule, String inputType, boolean siteScoped, boolean active) {
		Long id = jdbc.queryForObject("""
				insert into indicator (framework_code, code, name, evidence_rule, input_type, sort, active, site_scoped)
				values ('TNFD', ?, '시험 근거항목', ?, ?, 9999, ?, ?) returning id""", Long.class,
				"IT60-" + UUID.randomUUID().toString().substring(0, 8), rule, inputType, active, siteScoped);
		indicatorIds.add(id);
		return id;
	}

	private long 없는_기업_번호() {
		return jdbc.queryForObject("select coalesce(max(id), 0) + 1000 from organization", Long.class);
	}

	private long 없는_근거항목_번호() {
		return jdbc.queryForObject("select coalesce(max(id), 0) + 1000 from indicator", Long.class);
	}

	private ActorAuthenticationToken token(MemberRole role, long memberId, Long org) {
		Jwt jwt = Jwt.withTokenValue("evidence-input-test-" + memberId).header("alg", "none")
				.subject(String.valueOf(memberId)).build();
		return new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())),
				new Actor(memberId, role, org));
	}

	private Map<String, Object> 근거(long org, long item) {
		return jdbc.queryForMap("""
				select value_text, value_num, unit, source_kind, source_label, upload_id, verification, class,
				       origin_key, site_id, updated_at
				from evidence where org_id = ? and indicator_id = ?""", org, item);
	}

	/** 검증 절차(#61 등)를 거친 것처럼 저장된 기업 입력 근거를 VERIFIED 로 바꾼다. */
	private void 검증_완료로_바꾼다(long org, long item) {
		assertThat(jdbc.update("update evidence set verification = 'VERIFIED' where org_id = ? and indicator_id = ?", org,
				item)).isEqualTo(1);
	}

	private int 근거_수(long org, long item) {
		return jdbc.queryForObject("select count(*) from evidence where org_id = ? and indicator_id = ?", Integer.class,
				org, item);
	}

	private Map<String, Object> 설명(long org, long item) {
		return jdbc.queryForMap("""
				select kind, reason, plan, estimate_value, method, assumption, updated_by, updated_at
				from indicator_explanation where org_id = ? and indicator_id = ?""", org, item);
	}

	/** 저장된 못 채운 이유의 사업장 번호(기업 공통이면 null) */
	private Long 설명_사업장(long org, long item) {
		return jdbc.queryForObject("select site_id from indicator_explanation where org_id = ? and indicator_id = ?",
				Long.class, org, item);
	}

	/** GET /report/items(TNFD) 를 불러 근거항목 번호 → 응답 한 줄로 돌려준다. site · status 는 주면 거른다 */
	private Map<Long, JsonNode> 목록(ActorAuthenticationToken who, Long site, String status) throws Exception {
		var request = get("/api/v1/report/items").param("framework", "TNFD").with(authentication(who));
		if (site != null) {
			request.param("site", String.valueOf(site));
		}
		if (status != null) {
			request.param("status", status);
		}
		String body = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		Map<Long, JsonNode> result = new java.util.HashMap<>();
		for (JsonNode item : mapper.readTree(body)) {
			result.put(item.path("id").asLong(), item);
		}
		return result;
	}

	/** 진단 저장이 남기는 것과 같은 현재 자동 근거 한 줄(지금 사업장 입력 번호로 한 진단 + assessment 출처)을 넣는다 */
	private void 자동_근거(long org, long site, long item) {
		// 1) 지금 사업장 입력 번호로 한 진단 한 건(그래야 보고서가 "현재 근거"로 본다)
		Long assessment = jdbc.queryForObject("""
				insert into assessment (site_id, table_versions, radius_m, summary, input, spatial, site_input_revision,
				                        result_snapshot)
				select id, '{}'::jsonb, '{1000}', '{}'::jsonb, '{}'::jsonb, '{}'::jsonb, input_revision, '{}'::jsonb
				from site where id = ? returning id""", Long.class, site);
		// 2) 그 진단이 만든 자동 근거 문장
		jdbc.update("""
				insert into evidence (org_id, site_id, indicator_id, value_text, source_kind, source_label, confidence,
				                      verification, class, updated_at, assessment_id, origin_key)
				values (?, ?, ?, '합성 진단 문장', 'DIAG', '사업장 진단', 'MEDIUM', 'PREDICTED', 'SECURED', now(), ?,
				        'assessment')""", org, site, item, assessment);
	}

	private int 설명_수(long org, long item) {
		return jdbc.queryForObject("select count(*) from indicator_explanation where org_id = ? and indicator_id = ?",
				Integer.class, org, item);
	}

	private long 디스크_파일_수(long org) throws IOException {
		Path dir = uploadDir.toAbsolutePath().normalize().resolve(String.valueOf(org));
		if (!Files.exists(dir)) {
			return 0;
		}
		try (Stream<Path> files = Files.list(dir)) {
			return files.count();
		}
	}
}
