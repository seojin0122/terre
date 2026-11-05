package kr.terre.domain.reference.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.reference.application.IndustryQueryService;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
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
import tools.jackson.databind.ObjectMapper;

/**
 * 업종 검색을 실제 DB 로 확인한다. 검색 쿼리(검색어 종류별 결과, KSIC11 한정, LIKE 특수문자, 국제 업종 연결)는
 * 서비스(IndustryQueryService)를 직접 불러 확인하고, 이슈 -31 의 "검색 → 선택 → 저장 → 재조회"와 사업장 응답의
 * 국제 업종은 사업장 API(HTTP)로 확인한다. 시험용 업종 · 국제 업종은 한 트랜잭션 안에서 넣고 끝나면 롤백해 DB 에 남지 않는다.
 * 시험용 코드는 ZZ 로 시작하고 이름에 "ZZ테스트" 를 붙여 실제 기준표와 겹치지 않게 했다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Transactional
class IndustrySearchIntegrationTest {

	private static final Path COMPANY_DIR = Path.of("build", "industry-search-it-" + UUID.randomUUID(), "empty");

	@Autowired MockMvc mvc;
	@Autowired IndustryQueryService industries;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper json;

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
		// 분류 체계가 다른 시험용 업종(BASIC): 코드 · 이름 · 국제 업종(ZZ01)이 위 업종과 겹치지만 어떤 검색에서도 나오면 안 된다
		jdbc.update("insert into industry (code, name, scheme) values ('ZZBASIC1', 'ZZ테스트 제조업 기본분류', 'BASIC')");
		jdbc.update("insert into industry_isic (industry_code, isic_code) values ('ZZBASIC1', 'ZZ01')");

		long orgId = jdbc.queryForObject("insert into organization (name, plan, contract_status) values (?, ?, ?) returning id",
				Long.class, "합성 업종 검색 기업 " + UUID.randomUUID(), "FREE", "ACTIVE");
		Jwt jwt = Jwt.withTokenValue("industry-search-test").header("alg", "none").subject("1").build();
		token = new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CORP")),
				new Actor(1L, MemberRole.CORP, orgId));
	}

	// 검색어와 걸려야 하는 KSIC11 업종 수. ZZ01(창고)은 두 업종에 모두 연결돼 있어서 국제 업종 이름으로 찾으면 둘 다 걸린다.
	// 분류 체계가 KSIC 가 아닌 업종(BASIC)은 같은 검색어에 걸리게 만들어 두었어도 어떤 검색에서도 빠져야 한다(코드 · 이름 · 국제 업종).
	@ParameterizedTest(name = "[{0}] → KSIC11 {1}개만")
	@CsvSource({"ZZ10, 2", "ZZ테스트 제조, 1", "ZZ테스트 창고, 2", "ZZ WAREHOUSING, 2", "ZZBASIC, 0"})
	void 코드_이름_국제_업종의_한글_영문_이름으로_KSIC11_업종만_찾는다(String keyword, int expected) {
		assertThat(industries.search(keyword)).hasSize(expected).noneMatch(m -> m.code().equals("ZZBASIC1"));
	}

	@Test
	void 국제_업종이_둘이면_국제_업종_코드순으로_이름과_함께_묶이고_기준_활동_수와_처리_방식도_담긴다() {
		assertThat(industries.search("ZZ102")).containsExactly(new IndustryMatch("ZZ102", "ZZ테스트 발전업",
				List.of(new Isic("ZZ01", "ZZ테스트 창고"), new Isic("ZZ02", "ZZ테스트 전력")), 2, "select"));
	}

	@ParameterizedTest(name = "[{0}]")
	@ValueSource(strings = {"%", "!"})
	void LIKE_특수문자는_모든_업종에_걸리지_않고_글자_그대로_찾는다(String keyword) {
		// 이름 · 코드에 이 글자가 들어 있는 업종이 없으므로 빈 목록이어야 한다("%" 가 와일드카드로 쓰이면 전부 걸리고, "!" 는 이스케이프 문자 자체라 따로 확인한다)
		assertThat(industries.search(keyword)).isEmpty();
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

	@ParameterizedTest
	@ValueSource(ints = {2, 3, 19, 31})
	void 검색과_KSIC_재진입_조회는_후보_전체와_미확정_상태를_같이_반환한다(int size) throws Exception {
		jdbc.update("insert into industry (code,name,scheme) values ('ZZ103','ZZ테스트 복수 후보','KSIC11')");
		// 역순 저장으로 DB 입력 순서가 후보 선택이나 표시 순서가 되지 않음을 확인한다.
		for (int i = size - 1; i >= 0; i--) {
			String code = "ZT%02d".formatted(i);
			jdbc.update("insert into isic (code,name_en,revision) values (?,?,5)", code, "Synthetic, candidate " + i);
			jdbc.update("insert into industry_isic (industry_code,isic_code) values ('ZZ103',?)", code);
		}
		List<Map<String, Object>> paths = new ArrayList<>();
		for (int i = 0; i < size; i++) paths.add(Map.of("ksicCode", "ZZ103", "isic4Code", "ZZ01",
				"isic5Code", "ZT%02d".formatted(i), "sourceRow", i + 2));
		long version = jdbc.queryForObject("""
				insert into table_version(kind,label,file_sha256,metadata,active)
				values('INDUSTRY_MAPPING','합성 검색 매핑',?,?::jsonb || jsonb_build_object('isic4_basis',jsonb_build_object(
				    'isics',(select coalesce(jsonb_agg(to_jsonb(i) order by i.code),'[]'::jsonb) from isic i where revision=4),
				    'links',(select coalesce(jsonb_agg(to_jsonb(l) order by l.industry_code,l.isic_code),'[]'::jsonb)
				             from industry_isic l join isic i on i.code=l.isic_code where i.revision=4))),true) returning id
				""", Long.class, "a".repeat(64), json.writeValueAsString(Map.of("source_versions",
				Map.of("isic", "ISIC Rev.5", "fixture", "search-" + size), "source_paths", paths)));

		mvc.perform(get("/api/v1/reference/industries").param("q", "ZZ103").with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].candidates.length()").value(size))
				.andExpect(jsonPath("$[0].mappingStatus").value("REQUIRES_ACTIVITY_DETAIL"))
				.andExpect(jsonPath("$[0].mappedCode").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$[0].requiresActivityDetail").value(true))
				.andExpect(jsonPath("$[0].isicRevision").value(5))
				.andExpect(jsonPath("$[0].isicCodes").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$[0].industryMapping.candidates.length()").value(size))
				.andExpect(jsonPath("$[0].industryMapping.provenance.versionId").value(version))
				.andExpect(jsonPath("$[0].industryMapping.provenance.fileSha256").value("a".repeat(64)));

		var response = mvc.perform(get("/api/v1/reference/industries/ZZ103").with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.candidates.length()").value(size))
				.andExpect(jsonPath("$.candidates[0].code").value("ZT00"))
				.andExpect(jsonPath("$.candidates[0].title").value("Synthetic, candidate 0"))
				.andExpect(jsonPath("$.candidates[" + (size - 1) + "].code").value("ZT%02d".formatted(size - 1)))
				.andExpect(jsonPath("$.mappingStatus").value("REQUIRES_ACTIVITY_DETAIL"))
				.andExpect(jsonPath("$.mappedCode").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.requiresActivityDetail").value(true))
				.andExpect(jsonPath("$.industryMapping.provenance.versionId").value(version))
				.andExpect(jsonPath("$.industryMapping.provenance.label").value("합성 검색 매핑"))
				.andExpect(jsonPath("$.industryMapping.provenance.sources.fixture").value("search-" + size))
				.andReturn().getResponse().getContentAsString();
		assertThat(response).doesNotContain("\"mappedCode\":\"ZT00\"");
		assertThat(industries.findByCode("ZZ103").orElseThrow().isics()).isEmpty();
	}

	@Test
	void 공식_매핑이_없으면_기존_ISIC4를_ISIC5_자동_후보로_표시하지_않는다() throws Exception {
		mvc.perform(get("/api/v1/reference/industries/ZZ101").with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.isicCodes").value("ZZ01"))
				.andExpect(jsonPath("$.mappingStatus").value("UNMAPPED"))
				.andExpect(jsonPath("$.industryMapping").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.mappedCode").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.requiresActivityDetail").value(false))
				.andExpect(jsonPath("$.isicRevision").value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void 후보_없는_업종은_미연결이고_없는_업종이나_다른_분류체계는_404다() throws Exception {
		jdbc.update("insert into industry (code,name,scheme) values ('ZZ104','ZZ테스트 연결 없음','KSIC11')");
		mvc.perform(get("/api/v1/reference/industries/ZZ104").with(authentication(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.candidates").isEmpty())
				.andExpect(jsonPath("$.mappingStatus").value("UNMAPPED"))
				.andExpect(jsonPath("$.mappedCode").value(org.hamcrest.Matchers.nullValue()));
		mvc.perform(get("/api/v1/reference/industries/ZZ404").with(authentication(token))).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/reference/industries/ZZBASIC1").with(authentication(token))).andExpect(status().isNotFound());
	}

	@Test
	void 단건_후보_조회도_로그인이_필요하다() throws Exception {
		mvc.perform(get("/api/v1/reference/industries/ZZ102")).andExpect(status().isUnauthorized());
	}
}
