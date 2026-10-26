package kr.terre.domain.reference.presentation;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import org.springframework.transaction.annotation.Transactional;

/**
 * 업종 검색(GET /api/v1/reference/industries)을 실제 DB 로 확인한다: 검색어 종류별 결과, LIKE 특수문자,
 * 검색 → 선택 → 저장 → 재조회 왕복. 시험용 업종 · 국제 업종은 한 트랜잭션 안에서 넣고 끝나면 롤백해 DB 에 남지 않는다.
 * 시험용 코드는 ZZ 로 시작하고 이름에 "ZZ테스트" 를 붙여 실제 기준표와 겹치지 않게 했다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Transactional
class IndustrySearchIntegrationTest {

	private static final Path COMPANY_DIR = Path.of("build", "industry-search-it-" + UUID.randomUUID(), "empty");

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;

	private ActorAuthenticationToken token;

	@DynamicPropertySource
	static void excludeCompanyFiles(DynamicPropertyRegistry properties) {
		properties.add("terre.company-dir", () -> COMPANY_DIR.toAbsolutePath().toString());
	}

	@BeforeEach
	void 시험용_업종과_국제_업종과_기업_담당자를_준비한다() {
		// 업종 두 개: ZZ101 은 국제 업종 하나, ZZ102 는 국제 업종 둘(복수 업종)
		jdbc.update("insert into industry (code, name, scheme) values ('ZZ101', 'ZZ테스트 제조업', 'KSIC11')");
		jdbc.update("insert into industry (code, name, scheme, encore_rows, energy_mode) "
				+ "values ('ZZ102', 'ZZ테스트 발전업', 'KSIC11', 2, 'select')");
		// 국제 업종 둘: 한글 이름과 영문 이름(영문은 대문자가 섞여 있어도 소문자 검색어로 찾아져야 한다)
		jdbc.update("insert into isic (code, name_ko, name_en) values ('ZZ01', 'ZZ테스트 창고', 'ZZ Warehousing')");
		jdbc.update("insert into isic (code, name_ko, name_en) values ('ZZ02', 'ZZ테스트 전력', 'ZZ Power')");
		jdbc.update("insert into industry_isic (industry_code, isic_code) values ('ZZ101', 'ZZ01')");
		jdbc.update("insert into industry_isic (industry_code, isic_code) values ('ZZ102', 'ZZ02')");
		jdbc.update("insert into industry_isic (industry_code, isic_code) values ('ZZ102', 'ZZ01')");

		long orgId = jdbc.queryForObject("insert into organization (name, plan, contract_status) values (?, ?, ?) returning id",
				Long.class, "합성 업종 검색 기업 " + UUID.randomUUID(), "FREE", "ACTIVE");
		Jwt jwt = Jwt.withTokenValue("industry-search-test").header("alg", "none").subject("1").build();
		token = new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CORP")),
				new Actor(1L, MemberRole.CORP, orgId));
	}

	// 검색어와 걸려야 하는 업종 수. ZZ01(창고)은 두 업종에 모두 연결돼 있어서 국제 업종 이름으로 찾으면 둘 다 걸린다
	@ParameterizedTest(name = "[{0}] → {1}개")
	@CsvSource({"ZZ10, 2", "ZZ테스트 제조, 1", "ZZ테스트 창고, 2", "zz warehousing, 2", "ZZ WAREHOUSING, 2", "ZZ power, 1"})
	void 코드_앞부분_업종_이름_국제_업종의_한글_이름과_영문_이름으로_찾는다(String keyword, int expected) throws Exception {
		mvc.perform(get("/api/v1/reference/industries").param("q", keyword).with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(expected));
	}

	@Test
	void 국제_업종이_둘이면_코드순으로_이어지고_복수_업종이며_기준_활동_수와_처리_방식도_담긴다() throws Exception {
		mvc.perform(get("/api/v1/reference/industries").param("q", "ZZ102").with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].code").value("ZZ102"))
				.andExpect(jsonPath("$[0].name").value("ZZ테스트 발전업"))
				.andExpect(jsonPath("$[0].isicCodes").value("ZZ01, ZZ02"))
				.andExpect(jsonPath("$[0].isicNames").value("ZZ테스트 창고, ZZ테스트 전력"))
				.andExpect(jsonPath("$[0].multiIsic").value(true))
				.andExpect(jsonPath("$[0].encoreRows").value(2))
				.andExpect(jsonPath("$[0].energyMode").value("select"));
	}

	@ParameterizedTest(name = "[{0}]")
	@ValueSource(strings = {"%", "_", "!"})
	void LIKE_특수문자는_모든_업종에_걸리지_않고_글자_그대로_찾는다(String keyword) throws Exception {
		// 이름 · 코드에 이 글자가 들어 있는 업종이 없으므로 빈 목록이어야 한다("%" 가 와일드카드로 쓰이면 전부 걸린다)
		mvc.perform(get("/api/v1/reference/industries").param("q", keyword).with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void 검색한_업종을_골라_사업장으로_저장하면_다시_조회해도_같은_업종이다() throws Exception {
		// 검색 → 선택: 결과의 첫 줄(ZZ101)을 고른다
		mvc.perform(get("/api/v1/reference/industries").param("q", "ZZ테스트 제조").with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].code").value("ZZ101"));

		// 저장: 고른 업종 코드로 사업장을 등록한다
		String body = """
				{"name":"합성 사업장","lat":37.5,"lng":127.0,"industryCode":"ZZ101"}
				""";
		String location = mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.industryCode").value("ZZ101"))
				.andReturn().getResponse().getContentAsString();
		long siteId = Long.parseLong(location.replaceAll(".*\"id\":(\\d+).*", "$1"));

		// 재조회: 상세에서도 같은 업종 코드와 이름이 나온다
		mvc.perform(get("/api/v1/sites/{id}", siteId).with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.industryCode").value("ZZ101"))
				.andExpect(jsonPath("$.industryName").value("ZZ테스트 제조업"));
	}

	@Test
	void 저장한_사업장을_조회하면_업종에_연결된_국제_업종이_검색_결과와_같은_형식으로_나온다() throws Exception {
		// 등록: 국제 업종이 둘인 업종(ZZ102)으로 사업장을 등록한다. 등록 응답에도 같은 값이 담긴다
		String registered = mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"합성 발전소\",\"lat\":37.5,\"lng\":127.0,\"industryCode\":\"ZZ102\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.isicCodes").value("ZZ01, ZZ02"))
				.andReturn().getResponse().getContentAsString();
		long siteId = Long.parseLong(registered.replaceAll(".*\"id\":(\\d+).*", "$1"));

		// 상세 재조회: 코드순으로 이어진 코드와 이름, 복수 업종 표시가 나온다
		mvc.perform(get("/api/v1/sites/{id}", siteId).with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.isicCodes").value("ZZ01, ZZ02"))
				.andExpect(jsonPath("$.isicNames").value("ZZ테스트 창고, ZZ테스트 전력"))
				.andExpect(jsonPath("$.multiIsic").value(true));

		// 목록 재조회: 같은 값이 나온다
		mvc.perform(get("/api/v1/sites").with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].isicCodes").value("ZZ01, ZZ02"))
				.andExpect(jsonPath("$[0].multiIsic").value(true));

		// 업종을 고르지 않은 사업장은 국제 업종이 null, 복수 업종이 아니다
		mvc.perform(post("/api/v1/sites").with(authentication(token))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"업종 없는 사업장\",\"lat\":37.5,\"lng\":127.0}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.isicCodes").doesNotExist())
				.andExpect(jsonPath("$.multiIsic").value(false));
	}

	// KSIC 업종 선택 화면이므로 분류 체계가 KSIC11 이 아닌 업종(기본값 BASIC)은 어떤 검색어로도 나오면 안 된다.
	// 시험용 BASIC 업종(ZZBASIC1)은 업종 코드 · 이름 · 국제 업종(ZZ01)이 KSIC11 시험 업종과 겹치게 만들었다.
	@ParameterizedTest(name = "[{0}] → KSIC11 {1}개만")
	@CsvSource({"ZZBASIC, 0", "ZZ테스트 제조, 1", "ZZ테스트 창고, 2", "zz warehousing, 2"})
	void 검색은_KSIC11_업종만_돌려주고_다른_분류_체계의_업종은_뺀다(String keyword, int expected) throws Exception {
		jdbc.update("insert into industry (code, name, scheme) values ('ZZBASIC1', 'ZZ테스트 제조업 기본분류', 'BASIC')");
		jdbc.update("insert into industry_isic (industry_code, isic_code) values ('ZZBASIC1', 'ZZ01')");

		mvc.perform(get("/api/v1/reference/industries").param("q", keyword).with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(expected))
				.andExpect(jsonPath("$[?(@.code == 'ZZBASIC1')]").isEmpty());
	}

	@Test
	void 검색어가_없으면_빈_목록이다() throws Exception {
		mvc.perform(get("/api/v1/reference/industries").with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));
	}
}
