package kr.terre.domain.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.domain.project.model.ProjectRepository;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 전용 PostGIS의 임시 스키마에서 프로젝트 API와 실제 저장·집계를 검증한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProjectApiIntegrationTest {
    private static final String SCHEMA = "project_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Path COMPANY_DIR = Path.of("build", "project-company-empty-" + UUID.randomUUID());
    private static final Actor CONSULTANT = new Actor(1000, MemberRole.CONSULTANT, null);
    private static final Actor ADMIN = new Actor(1001, MemberRole.ADMIN, null);
    private static final Actor CORP = new Actor(101, MemberRole.CORP, 100L);
    private static final String BODY = "{\"orgId\":100,\"regionCode\":\"1101000100\",\"startMonth\":\"2026-10\"}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ProjectRepository projects;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoBean TokenStore tokenStore;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://[^/]+/terre_(projects|tiles)_test(?:\\?.*)?")) {
            throw new IllegalStateException("terre_projects_test 또는 terre_tiles_test 전용 PostGIS DB를 지정해 주세요");
        }
        registry.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        registry.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", ""));
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        registry.add("terre.company-dir", () -> COMPANY_DIR.toAbsolutePath().toString());
        registry.add("terre.company-mapping-file", () -> "");
        registry.add("terre.admin-password", () -> "");
    }

    @BeforeEach
    void 합성_자료만_준비한다() throws Exception {
        Files.createDirectories(COMPANY_DIR);
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        jdbc.execute("truncate organization, member, admin_region cascade");
        jdbc.update("""
                insert into organization(id,name,plan,contract_status) values
                (100,'가상 가 고객','FREE','ACTIVE'), (101,'가상 나 고객','FREE','ACTIVE'),
                (200,'가상 종료 고객','FREE','ENDED'), (300,'가상 미계약 고객','FREE','NONE'),
                (400,'가상 담당자 없는 고객','FREE','ACTIVE')
                """);
        jdbc.update("""
                insert into member(id,org_id,email,password_hash,name,role,status) values
                (1000,null,'consultant@example.test','unused','가상 컨설턴트','CONSULTANT','ACTIVE'),
                (1001,null,'admin@example.test','unused','가상 관리자','ADMIN','ACTIVE'),
                (1002,null,'otherconsultant@example.test','unused','가상 다른 컨설턴트','CONSULTANT','ACTIVE'),
                (101,100,'corp1@example.test','unused','가상 기업 담당자','CORP','ACTIVE'),
                (102,101,'corp2@example.test','unused','가상 다른 담당자','CORP','ACTIVE'),
                (201,200,'ended@example.test','unused','가상 종료 담당자','CORP','ACTIVE')
                """);
        region("11", "SIDO", null);
        region("11010", "SGG", "11");
        region("1101000100", "EMD", "11010");
    }

    @AfterAll
    void 임시_스키마를_정리한다() throws Exception {
        jdbc.execute("drop schema " + SCHEMA + " cascade");
        Files.deleteIfExists(COMPANY_DIR);
    }

    @Test
    void 생성_후_목록에서_같은_자료와_작성자를_확인한다() throws Exception {
        var created = mvc.perform(as(CONSULTANT, post("/api/v1/projects")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.orgId").value(100))
                .andExpect(jsonPath("$.orgName").value("가상 가 고객"))
                .andExpect(jsonPath("$.regionName").value("가상 전체 1101000100"))
                .andExpect(jsonPath("$.startMonth").value("2026-10"))
                .andExpect(jsonPath("$.lastRecordMonth").isEmpty()).andExpect(jsonPath("$.records").value(0))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();
        assertThat(jdbc.queryForObject("select created_by from customer_project where id=?", Long.class, id)).isEqualTo(1000);
        mvc.perform(as(ADMIN, get("/api/v1/projects"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(id));
    }

    @Test
    void 관리자도_생성할_수_있다() throws Exception {
        mvc.perform(as(ADMIN, post("/api/v1/projects")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select created_by from customer_project", Long.class)).isEqualTo(1001);
    }

    @Test
    void 기업_담당자는_목록과_고객선택과_생성을_모두_거절한다() throws Exception {
        for (var request : List.of(get("/api/v1/projects"), get("/api/v1/projects/customers"),
                post("/api/v1/projects").contentType(MediaType.APPLICATION_JSON).content(BODY))) {
            mvc.perform(as(CORP, request)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        assertNoProjects();
    }

    @Test
    void 미로그인은_세_API를_모두_거절한다() throws Exception {
        mvc.perform(get("/api/v1/projects")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/projects/customers")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/projects").contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isUnauthorized());
        assertNoProjects();
    }

    @Test
    void 고객선택은_계약중이고_기업담당자가_있는_기업만_이름순이다() throws Exception {
        mvc.perform(as(CONSULTANT, get("/api/v1/projects/customers"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].id").value(100))
                .andExpect(jsonPath("$[1].id").value(101)).andExpect(jsonPath("$[0].name").value("가상 가 고객"));
        mvc.perform(as(ADMIN, get("/api/v1/projects/customers"))).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(longs = {200, 300, 999, -1, 0})
    void 계약종료_미계약_없는_고객은_400이고_저장하지_않는다(long orgId) throws Exception {
        reject(BODY.replace("\"orgId\":100", "\"orgId\":" + orgId), "CUSTOMER_NOT_ACTIVE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"11", "11010", "999999", "11,1101000100", "ab", ""})
    void 읍면동이_아니거나_없는_대상지는_400이고_저장하지_않는다(String region) throws Exception {
        reject(BODY.replace("1101000100", region), "INVALID_REQUEST");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-00", "2026-13", "2026-1", "0000-10", "10000-01", "2026-10-01", " 2026-10", ""})
    void 잘못된_연월은_400이고_저장하지_않는다(String month) throws Exception {
        reject(BODY.replace("2026-10", month), "INVALID_MONTH");
    }

    @Test
    void 필수값_누락과_잘못된_JSON은_저장하지_않는다() throws Exception {
        reject("{\"orgId\":100,\"regionCode\":\"1101000100\"}", "INVALID_MONTH");
        reject("{\"regionCode\":\"1101000100\",\"startMonth\":\"2026-10\"}", "CUSTOMER_NOT_ACTIVE");
        reject("{\"orgId\":100,\"startMonth\":\"2026-10\"}", "INVALID_REQUEST");
        reject("{", "INVALID_REQUEST");
        reject("null", "INVALID_REQUEST");
    }

    @Test
    void 마지막_월과_건수는_프로젝트별_실제_관측을_읽고_후보는_세지_않는다() throws Exception {
        project(500, 100);
        project(501, 101);
        jdbc.update("""
                insert into species_observation(project_id,upload_no,row_no,species_name,observed_on,observed_precision,created_at)
                values (500,1,1,'가상 미매칭종','2024-05-17','DAY','2026-10-01'),
                       (500,1,2,'가상 좌표없는종','2025-07-01','MONTH','2026-10-02'),
                       (501,1,1,'가상 다른프로젝트종','2026-09-01','MONTH','2026-10-03')
                """);
        jdbc.update("""
                insert into species_candidate(region_code,project_id,species_name,source_kind,source_label,source_ref,observed_year)
                values ('1101000100',500,'가상 후보','MANUAL','가상 출처','가상 참조',2026)
                """);
        mvc.perform(as(CONSULTANT, get("/api/v1/projects"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[1].id").value(500))
                .andExpect(jsonPath("$[1].lastRecordMonth").value("2025-07"))
                .andExpect(jsonPath("$[1].records").value(2))
                .andExpect(jsonPath("$[0].id").value(501))
                .andExpect(jsonPath("$[0].lastRecordMonth").value("2026-09"))
                .andExpect(jsonPath("$[0].records").value(1));
    }

    @Test
    void 계약종료_프로젝트는_목록에서만_제외하고_기존_관측은_보존한다() throws Exception {
        project(500, 100);
        jdbc.update("""
                insert into species_observation(project_id,upload_no,row_no,species_name,observed_on,observed_precision)
                values (500,1,1,'가상종','2024-01-01','YEAR')
                """);
        jdbc.update("update organization set contract_status='ENDED' where id=100");
        mvc.perform(as(CONSULTANT, get("/api/v1/projects"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        assertThat(jdbc.queryForObject("select count(*) from customer_project where id=500", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from species_observation where project_id=500", Integer.class)).isEqualTo(1);
    }

    @Test
    void 같은_생성시각이면_번호_내림차순이고_다른_컨설턴트의_프로젝트도_직원이_볼_수_있다() throws Exception {
        project(500, 100);
        project(501, 101);
        jdbc.update("update customer_project set created_by=1002 where id=501");
        jdbc.update("update customer_project set created_at='2026-10-01T00:00:00Z'");
        mvc.perform(as(CONSULTANT, get("/api/v1/projects"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(501)).andExpect(jsonPath("$[1].id").value(500));
    }

    @Test
    void 저장중_DB_오류가_나면_전체_생성을_롤백한다() throws Exception {
        Actor missingMember = new Actor(9999, MemberRole.CONSULTANT, null);
        mvc.perform(as(missingMember, post("/api/v1/projects")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        assertNoProjects();
    }

    @Test
    void 생성_트랜잭션의_고객_읽기잠금은_동시_계약변경을_막는다() {
        var transactions = new TransactionTemplate(transactionManager);
        var executor = Executors.newSingleThreadExecutor();
        try {
            transactions.executeWithoutResult(status -> {
                assertThat(projects.lockActiveCustomer(100)).isTrue();
                var blocked = executor.submit(() -> {
                    try {
                        transactions.executeWithoutResult(other -> {
                            jdbc.execute("set local lock_timeout='300ms'");
                            jdbc.update("update organization set contract_status='ENDED' where id=100");
                        });
                        return false;
                    } catch (Exception exception) {
                        Throwable cause = exception;
                        while (cause.getCause() != null) cause = cause.getCause();
                        return cause instanceof SQLException sql && "55P03".equals(sql.getSQLState());
                    }
                });
                try { assertThat(blocked.get(5, TimeUnit.SECONDS)).isTrue(); }
                catch (Exception exception) { throw new AssertionError(exception); }
            });
        } finally {
            executor.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select contract_status from organization where id=100", String.class)).isEqualTo("ACTIVE");
    }

    @Test
    void 기존_지역조회에서_없는_지역은_그대로_404다() throws Exception {
        mvc.perform(as(CONSULTANT, get("/api/v1/regions/999999"))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REGION_NOT_FOUND"));
    }

    private void reject(String body, String code) throws Exception {
        mvc.perform(as(CONSULTANT, post("/api/v1/projects")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code));
        assertNoProjects();
    }

    private void assertNoProjects() {
        assertThat(jdbc.queryForObject("select count(*) from customer_project", Integer.class)).isZero();
    }

    private void project(long id, long orgId) {
        jdbc.update("insert into customer_project(id,org_id,region_code,start_month,created_by) values (?,?,'1101000100','2026-10',1000)", id, orgId);
    }

    private void region(String code, String level, String parent) {
        jdbc.update("""
                insert into admin_region(code,name,full_name,level,parent_code,geom,source)
                values (?,? ,?,?,?,ST_Multi(ST_GeomFromText('POLYGON((127 37,127.01 37,127.01 37.01,127 37.01,127 37))',4326)),'가상 자료')
                """, code, "가상 " + code, "가상 전체 " + code, level, parent);
    }

    private static MockHttpServletRequestBuilder as(Actor actor, MockHttpServletRequestBuilder request) {
        Jwt jwt = Jwt.withTokenValue("project-test").header("alg", "none").subject(Long.toString(actor.memberId())).build();
        return request.with(authentication(new ActorAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_" + actor.role().name())), actor)));
    }
}
