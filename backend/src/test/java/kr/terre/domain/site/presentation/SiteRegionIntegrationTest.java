package kr.terre.domain.site.presentation;

import static org.assertj.core.api.Assertions.assertThat;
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
import java.util.stream.Stream;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 합성 도형·부모 관계만 사용하며 요청→저장→재조회와 기존 진단 입력 규칙을 확인한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Transactional
class SiteRegionIntegrationTest {
    private static final Path COMPANY_DIR = Path.of("build", "site-region-it-" + UUID.randomUUID(), "empty");
    private static final String EMD_A = "9910000100";
    private static final String EMD_B = "9920000100";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired EntityManager em;
    @Autowired ObjectMapper json;
    private long orgId;
    private ActorAuthenticationToken token;

    @DynamicPropertySource
    static void excludeCompanyFiles(DynamicPropertyRegistry properties) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://[^/]+/terre_(regions|tiles|site_regions)_test(?:\\?.*)?")) {
            throw new IllegalStateException("행정구역 회귀는 전용 PostGIS 테스트 DB를 지정해야 합니다.");
        }
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", ""));
        properties.add("terre.company-dir", () -> COMPANY_DIR.toAbsolutePath().toString());
        properties.add("terre.company-mapping-file", () -> "");
    }

    @BeforeEach
    void prepare() {
        orgId = db.queryForObject("INSERT INTO organization(name,plan,contract_status) VALUES (?,'FREE','ACTIVE') RETURNING id",
                Long.class, "합성 행정구역 기업 " + UUID.randomUUID());
        token = actor(MemberRole.CORP, orgId);
        region("51", "첫시도", "SIDO", null, 126.8, 127.2);
        region("52", "둘시도", "SIDO", null, 126.8, 127.2);
        region("51720", "첫시군구", "SGG", "51", 126.8, 127.0);
        region("52720", "둘시군구", "SGG", "52", 127.0, 127.2);
        // 읍면동 코드의 앞자리는 부모 코드와 일부러 다르게 둔다.
        region(EMD_A, "첫행정동", "EMD", "51720", 126.8, 127.0);
        region(EMD_B, "둘행정동", "EMD", "52720", 127.0, 127.2);
    }

    @Test
    void 접두어가_아닌_부모_관계로_저장_목록_상세를_왕복한다() throws Exception {
        var request = body(126.9);
        request.put("sidoCode", "51");
        request.put("sggCode", "51720");
        JsonNode saved = create(request);
        long id = saved.path("id").asLong();
        checkRegion(saved, EMD_A, "51", "51720");
        assertThat(saved.path("regionName").asString()).isEqualTo("합성 첫행정동");
        assertThat(saved.path("sidoName").asString()).isEqualTo("첫시도");
        assertThat(saved.path("sggName").asString()).isEqualTo("첫시군구");
        flush();
        assertThat(db.queryForObject("SELECT region_code FROM site WHERE id=?", String.class, id)).isEqualTo(EMD_A);
        checkRegion(detail(id), EMD_A, "51", "51720");
        checkRegion(response(mvc.perform(get("/api/v1/sites").with(authentication(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray()).path(0), EMD_A, "51", "51720");
        assertThat(db.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name='site' AND column_name IN ('sido_code','sgg_code')", Integer.class)).isZero();
    }

    @Test
    void 미전송과_null은_대표_위치로_지역을_정하고_코드_한쪽만_보내도_대조한다() throws Exception {
        JsonNode first = create(body(126.9));
        var request = body(126.9);
        request.put("sidoCode", null);
        request.put("sggCode", null);
        checkRegion(update(first.path("id").asLong(), request), EMD_A, "51", "51720");
        request.put("sidoCode", "51");
        checkRegion(update(first.path("id").asLong(), request), EMD_A, "51", "51720");
        request.put("sidoCode", null);
        request.put("sggCode", "51720");
        checkRegion(update(first.path("id").asLong(), request), EMD_A, "51", "51720");
    }

    @Test
    void 위치를_옮기면_읍면동과_상위_관계를_바꾸고_입력_버전과_진단_캐시_규칙을_유지한다() throws Exception {
        long id = create(body(126.9)).path("id").asLong();
        flush();
        db.update("UPDATE site SET location_level='HIGH',priority_first=2,priority_check=3,priority_ref=4 WHERE id=?", id);
        long revision = revision(id);
        var same = body(126.9);
        same.put("sidoCode", "51");
        same.put("sggCode", "51720");
        checkRegion(update(id, same), EMD_A, "51", "51720");
        flush();
        assertThat(revision(id)).isEqualTo(revision);
        assertThat(db.queryForObject("SELECT location_level FROM site WHERE id=?", String.class, id)).isEqualTo("HIGH");
        checkRegion(update(id, body(127.1)), EMD_B, "52", "52720");
        flush();
        assertThat(revision(id)).isEqualTo(revision + 1);
        assertThat(db.queryForMap("SELECT location_level,priority_first,priority_check,priority_ref FROM site WHERE id=?", id).values()).containsOnlyNulls();
        checkRegion(detail(id), EMD_B, "52", "52720");
    }

    @ParameterizedTest(name = "{0}={1}")
    @MethodSource("invalidCodes")
    void 잘못된_코드는_등록과_수정을_거절하고_기존_행을_유지한다(String field, Object code) throws Exception {
        long id = create(body(126.9)).path("id").asLong();
        flush();
        Map<String, Object> before = row(id);
        var request = body(126.9);
        request.put(field, code);
        mvc.perform(post("/api/v1/sites").with(authentication(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(put("/api/v1/sites/{id}", id).with(authentication(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        flush();
        assertThat(row(id)).isEqualTo(before);
        assertThat(db.queryForObject("SELECT count(*) FROM site WHERE org_id=?", Integer.class, orgId)).isOne();
    }

    static Stream<Arguments> invalidCodes() {
        return Stream.of(Arguments.of("sidoCode", "52"), Arguments.of("sggCode", "52720"),
                Arguments.of("sidoCode", "51720"), Arguments.of("sggCode", "51"),
                Arguments.of("sidoCode", "99999"), Arguments.of("sggCode", EMD_A),
                Arguments.of("sidoCode", ""), Arguments.of("sggCode", " 51720 "),
                Arguments.of("sidoCode", "x"), Arguments.of("sggCode", "1"),
                Arguments.of("sggCode", "1".repeat(21)), Arguments.of("sggCode", Map.of("code", "51720")),
                Arguments.of("sidoCode", List.of("51")));
    }

    @Test
    void 경계_밖은_null이며_특정_지역_요청은_거절하고_이동하면_기존_지역을_비운다() throws Exception {
        var outside = body(128.0);
        long id = create(outside).path("id").asLong();
        checkRegion(detail(id), null, null, null);
        outside.put("sidoCode", "51");
        mvc.perform(put("/api/v1/sites/{id}", id).with(authentication(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(outside))).andExpect(status().isBadRequest());
        update(id, body(126.9));
        checkRegion(update(id, body(128.0)), null, null, null);
        flush();
        assertThat(db.queryForObject("SELECT region_code FROM site WHERE id=?", String.class, id)).isNull();
    }

    @Test
    void 경계선과_겹친_도형은_코드순으로_항상_같은_읍면동을_고른다() throws Exception {
        region("9800000100", "겹친행정동", "EMD", "52720", 126.8, 127.0);
        long id = create(body(127.0)).path("id").asLong();
        for (int attempt = 0; attempt < 3; attempt++) {
            checkRegion(update(id, body(127.0)), "9800000100", "52", "52720");
        }
    }

    @ParameterizedTest
    @MethodSource("incompleteParents")
    void 부모가_없거나_단계가_다르면_앞자리로_보충하지_않는다(String parent, String sido, String sgg) throws Exception {
        db.update("UPDATE admin_region SET parent_code=? WHERE code=?", parent, EMD_A);
        if ("51720".equals(parent)) db.update("UPDATE admin_region SET parent_code='9920000100' WHERE code='51720'");
        checkRegion(create(body(126.9)), EMD_A, sido, sgg);
    }

    static Stream<Arguments> incompleteParents() {
        return Stream.of(Arguments.of(null, null, null), Arguments.of("77777", null, null),
                Arguments.of("51", null, null), Arguments.of("51720", null, "51720"));
    }

    @Test
    void 여러_지역을_지나는_영역은_보존하고_요청_좌표가_아닌_내부_대표점의_지역을_쓴다() throws Exception {
        var request = body(128.0);
        request.put("boundary", json.readTree("""
                {"type":"Polygon","coordinates":[[[126.9,35.02],[127.1,35.02],[127.1,35.18],[126.9,35.18],[126.9,35.02]]]}
                """));
        request.put("areaHa", 12.34);
        JsonNode created = create(request);
        long id = created.path("id").asLong();
        checkRegion(created, EMD_A, "51", "51720");
        assertThat(created.path("lng").asDouble()).isEqualTo(127.0);
        assertThat(created.path("areaHa").asDouble()).isEqualTo(12.34);
        flush();
        assertThat(db.queryForObject("SELECT ST_Equals(boundary,ST_Multi(ST_GeomFromGeoJSON(?))) FROM site WHERE id=?",
                Boolean.class, json.writeValueAsString(request.get("boundary")), id)).isTrue();
        assertThat(detail(id).path("boundary").path("type").asString()).isEqualTo("Polygon");
    }

    @Test
    void 분리된_여러_영역도_원래_도형을_보존하고_대표점으로_지역을_정한다() throws Exception {
        var request = body(128.0);
        request.put("boundary", json.readTree("""
                {"type":"MultiPolygon","coordinates":[[[[126.85,35.02],[126.95,35.02],[126.95,35.1],[126.85,35.1],[126.85,35.02]]],[[[127.03,35.02],[127.17,35.02],[127.17,35.18],[127.03,35.18],[127.03,35.02]]]]}
                """));
        var saved = create(request);
        long id = saved.path("id").asLong();
        flush();
        String located = db.queryForObject("""
                SELECT r.code FROM site s JOIN admin_region r ON r.level='EMD' AND ST_Intersects(r.geom,s.geom)
                WHERE s.id=? ORDER BY r.code LIMIT 1
                """, String.class, id);
        assertThat(saved.path("regionCode").asString()).isEqualTo(located);
        assertThat(db.queryForObject("SELECT ST_Equals(boundary,ST_GeomFromGeoJSON(?)) FROM site WHERE id=?",
                Boolean.class, json.writeValueAsString(request.get("boundary")), id)).isTrue();
        assertThat(detail(id).path("boundary").path("type").asString()).isEqualTo("MultiPolygon");
    }

    @Test
    void 기존_코드가_없는_행은_조회만으로_바꾸지_않고_다음_저장에서_위치로_채운다() throws Exception {
        long id = create(body(126.9)).path("id").asLong();
        flush();
        db.update("UPDATE site SET region_code=NULL WHERE id=?", id);
        long revision = revision(id);
        checkRegion(detail(id), null, null, null);
        assertThat(db.queryForObject("SELECT region_code FROM site WHERE id=?", String.class, id)).isNull();
        checkRegion(response(mvc.perform(get("/api/v1/sites").with(authentication(token)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andReturn().getResponse().getContentAsByteArray()).path(0), null, null, null);
        checkRegion(update(id, body(126.9)), EMD_A, "51", "51720");
        flush();
        assertThat(revision(id)).isEqualTo(revision);
    }

    @Test
    void 다른_기업의_조회와_수정은_404이며_지역_검증보다_접근_확인을_먼저_한다() throws Exception {
        long id = create(body(126.9)).path("id").asLong();
        flush();
        Map<String, Object> before = row(id);
        var foreign = actor(MemberRole.CORP, orgId + 100000);
        mvc.perform(get("/api/v1/sites/{id}", id).with(authentication(foreign))).andExpect(status().isNotFound());
        var invalid = body(126.9);
        invalid.put("sidoCode", "52");
        mvc.perform(put("/api/v1/sites/{id}", id).with(authentication(foreign)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(invalid))).andExpect(status().isNotFound());
        assertThat(row(id)).isEqualTo(before);
    }

    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = {"ADMIN", "CONSULTANT"})
    void 기존_사업장_API는_관리자와_컨설턴트의_권한을_넓히지_않는다(MemberRole role) throws Exception {
        var denied = actor(role, orgId);
        mvc.perform(post("/api/v1/sites").with(authentication(denied)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body(126.9)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/sites").with(authentication(denied))).andExpect(status().isForbidden());
    }

    private void region(String code, String name, String level, String parent, double west, double east) {
        db.update("""
                INSERT INTO admin_region(code,name,full_name,level,parent_code,geom,source)
                VALUES (?,?,?,?,?,ST_Multi(ST_MakeEnvelope(?,35,?,35.2,4326)),'합성 기준자료')
                """, code, name, "합성 " + name, level, parent, west, east);
    }

    private ActorAuthenticationToken actor(MemberRole role, long org) {
        Jwt jwt = Jwt.withTokenValue("site-region-test").header("alg", "none").subject("1").build();
        return new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())),
                new Actor(1L, role, org));
    }

    private Map<String, Object> body(double lng) {
        var body = new LinkedHashMap<String, Object>();
        body.put("name", "합성 사업장");
        body.put("lat", 35.1);
        body.put("lng", lng);
        return body;
    }

    private JsonNode create(Map<String, Object> body) throws Exception {
        return response(mvc.perform(post("/api/v1/sites").with(authentication(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsByteArray());
    }

    private JsonNode update(long id, Map<String, Object> body) throws Exception {
        return response(mvc.perform(put("/api/v1/sites/{id}", id).with(authentication(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    private JsonNode detail(long id) throws Exception {
        return response(mvc.perform(get("/api/v1/sites/{id}", id).with(authentication(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    private JsonNode response(byte[] body) { return json.readTree(body); }
    private void flush() { em.flush(); em.clear(); }
    private long revision(long id) { return db.queryForObject("SELECT input_revision FROM site WHERE id=?", Long.class, id); }
    private Map<String, Object> row(long id) {
        return db.queryForMap("SELECT region_code,ST_AsEWKT(geom) geom,input_revision,location_level FROM site WHERE id=?", id);
    }
    private void checkRegion(JsonNode response, String emd, String sido, String sgg) {
        assertThat(response.path("regionCode").isNull() ? null : response.path("regionCode").asString()).isEqualTo(emd);
        assertThat(response.path("sidoCode").isNull() ? null : response.path("sidoCode").asString()).isEqualTo(sido);
        assertThat(response.path("sggCode").isNull() ? null : response.path("sggCode").asString()).isEqualTo(sgg);
    }
}
