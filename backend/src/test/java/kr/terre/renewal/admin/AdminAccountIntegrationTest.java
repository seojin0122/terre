package kr.terre.renewal.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.renewal.admin.dto.AdminUserUpdate;
import kr.terre.renewal.common.ApiException;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 관리자 고객 조회와 권한 변경만 실제 DB로 검증한다. 회사 자료나 AI 서버는 사용하지 않는다. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class AdminAccountIntegrationTest {
    static final String SCHEMA = "renewal_admin_" + UUID.randomUUID().toString().replace("-", "");
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired AdminAccountService accounts;
    @MockitoBean TokenStore tokens;

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry properties) {
        String url = System.getenv("RENEWAL_AUX_JDBC_URL");
        if (url == null) url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_(?:renewal|tiles)_test(?:\\?.*)?")) {
            throw new IllegalStateException("로컬/CI terre_renewal_test 또는 terre_tiles_test 전용 DB만 허용합니다");
        }
        final String testUrl = url;
        properties.add("spring.datasource.url", () -> testUrl + (testUrl.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        properties.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("SPRING_DATASOURCE_PASSWORD"));
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        properties.add("terre.company-dir", () -> "build/renewal-empty-company");
        properties.add("terre.company-mapping-file", () -> "");
        properties.add("terre.admin-password", () -> "");
        properties.add("DOC_ANALYSIS_ENABLED", () -> false);
    }

    @BeforeEach
    void seed() {
        assertThat(db.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member,admin_region CASCADE");
        db.execute("INSERT INTO organization(id,name,plan,contract_status) VALUES (101,'합성 고객 A','FREE','ACTIVE'),(102,'합성 고객 B','FREE','ACTIVE')");
        db.execute("""
                INSERT INTO member(id,org_id,email,password_hash,name,role,status,user_type,onboarded_at) VALUES
                (11,101,'a@example.invalid','unused','담당자 A','CORP','ACTIVE','ESG',now()),
                (12,102,'b@example.invalid','unused','담당자 B','CORP','ACTIVE','ENV',now()),
                (13,null,'consultant@example.invalid','unused','컨설턴트','CONSULTANT','ACTIVE',null,now()),
                (14,null,'admin-a@example.invalid','unused','관리자 A','ADMIN','ACTIVE',null,now()),
                (15,null,'admin-b@example.invalid','unused','관리자 B','ADMIN','ACTIVE',null,now())
                """);
        db.execute("INSERT INTO site(id,org_id,name,geom) VALUES (201,101,'합성 사업장 A',ST_SetSRID(ST_MakePoint(126.85,35.15),4326)),(202,102,'합성 사업장 B',ST_SetSRID(ST_MakePoint(126.86,35.16),4326))");
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, long id, MemberRole role, Long org) {
        Jwt jwt = Jwt.withTokenValue("integration-only").header("alg", "none").subject(String.valueOf(id)).build();
        return request.with(authentication(new ActorAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.name())), new Actor(id, role, org))));
    }

    @Test
    void administratorCanReadEachSelectedCustomerWithoutChangingMembership() throws Exception {
        mvc.perform(as(get("/api/v1/renewal/orgs"), 14, MemberRole.ADMIN, null))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(as(get("/api/v1/renewal/sites").param("orgId", "101"), 14, MemberRole.ADMIN, null))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(201)).andExpect(jsonPath("$[0].orgId").value(101));
        mvc.perform(as(get("/api/v1/renewal/sites").param("orgId", "102"), 14, MemberRole.ADMIN, null))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(202)).andExpect(jsonPath("$[0].orgId").value(102));
        assertThat(db.queryForObject("SELECT role FROM member WHERE id=14", String.class)).isEqualTo("ADMIN");
        assertThat(db.queryForObject("SELECT org_id FROM member WHERE id=14", Long.class)).isNull();
    }

    @Test
    void corporationCannotReadAnotherCustomerThroughQueryOrSiteIdentifier() throws Exception {
        mvc.perform(as(get("/api/v1/renewal/orgs"), 11, MemberRole.CORP, 101L))
                .andExpect(status().isForbidden());
        // 기업 담당자 요청의 orgId는 소속을 바꾸지 않는다. 자신의 목록만 받는다.
        mvc.perform(as(get("/api/v1/renewal/sites").param("orgId", "102"), 11, MemberRole.CORP, 101L))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(201));
        mvc.perform(as(get("/api/v1/renewal/sites/202"), 11, MemberRole.CORP, 101L))
                .andExpect(status().isNotFound());
    }

    @Test
    void corporationAndConsultantCannotReadOrChangeAccountPermissions() throws Exception {
        for (MemberRole role : List.of(MemberRole.CORP, MemberRole.CONSULTANT)) {
            long id = role == MemberRole.CORP ? 11 : 13;
            Long org = role == MemberRole.CORP ? 101L : null;
            mvc.perform(as(get("/api/v1/renewal/admin/users"), id, role, org)).andExpect(status().isForbidden());
            mvc.perform(as(put("/api/v1/renewal/admin/users/12").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"role\":\"ADMIN\",\"status\":\"DISABLED\"}"), id, role, org))
                    .andExpect(status().isForbidden());
        }
        assertThat(db.queryForObject("SELECT role FROM member WHERE id=12", String.class)).isEqualTo("CORP");
        assertThat(db.queryForObject("SELECT status FROM member WHERE id=12", String.class)).isEqualTo("ACTIVE");
    }

    @Test
    void simultaneousCrossDemotionCannotRemoveEveryAdministrator() throws Exception {
        var first = new kr.terre.renewal.security.Actor(14, "ADMIN", null, "FREE", null, "관리자 A", false);
        var second = new kr.terre.renewal.security.Actor(15, "ADMIN", null, "FREE", null, "관리자 B", false);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        Function<kr.terre.renewal.security.Actor, String> demote = actor -> {
            ready.countDown();
            try {
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("start timed out");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(interrupted);
            }
            try {
                accounts.updateUser(actor, actor.userId() == 14 ? 15 : 14, new AdminUserUpdate("CONSULTANT", null));
                return "APPLIED";
            } catch (ApiException rejected) {
                assertThat(rejected.getMessage()).contains("한 명");
                return "BLOCKED";
            }
        };
        try {
            var a = executor.submit(() -> demote.apply(first));
            var b = executor.submit(() -> demote.apply(second));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("APPLIED", "BLOCKED");
            assertThat(db.queryForObject("SELECT count(*) FROM member WHERE role='ADMIN' AND status='ACTIVE'", Integer.class))
                    .isEqualTo(1);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }
}
