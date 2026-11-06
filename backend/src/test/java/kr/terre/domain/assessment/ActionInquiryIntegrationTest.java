package kr.terre.domain.assessment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import kr.terre.domain.member.model.TokenStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 회사 원본과 공유 DB를 쓰지 않고, 전용 DB의 일회용 스키마에서 저장·HTTP 응답·권한을 검증한다. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class ActionInquiryIntegrationTest {
    static final String SCHEMA = "action_inquiry_it_" + UUID.randomUUID().toString().replace("-", "");
    static final Actor CORP = new Actor(1000, MemberRole.CORP, 100L);
    static final Actor FOREIGN = new Actor(2000, MemberRole.CORP, 200L);
    static final Actor CONSULTANT = new Actor(3000, MemberRole.CONSULTANT, null);
    @Autowired JdbcTemplate db;
    @Autowired AssessmentService assessments;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean TokenStore tokens;

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry properties) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_tiles_test(?:\\?.*)?")) {
            throw new IllegalStateException("전용 로컬·CI terre_tiles_test DB만 사용합니다.");
        }
        properties.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        properties.add("terre.company-dir", () -> Path.of("build", SCHEMA, "empty-company").toAbsolutePath().toString());
        properties.add("terre.company-mapping-file", () -> "");
        properties.add("terre.admin-password", () -> "");
    }

    static ActorAuthenticationToken token(Actor actor) {
        return new ActorAuthenticationToken(Jwt.withTokenValue("synthetic-task58-only").header("alg", "none")
                .subject(String.valueOf(actor.memberId())).build(),
                List.of(new SimpleGrantedAuthority("ROLE_" + actor.role().name())), actor);
    }

    @BeforeEach
    void fixtures() {
        assertThat(db.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member,industry,pressure_type,energy_source,table_version,issue_type,activity_type,protected_kind,protected_area,admin_region,species CASCADE");
        db.update("INSERT INTO organization(id,name,contract_status,plan) VALUES(100,'Synthetic A','ACTIVE','PRO'),(200,'Synthetic B','ACTIVE','FREE')");
        db.update("INSERT INTO member(id,email,password_hash,name,role,status,org_id) VALUES "
                + "(1000,'a@example.test','unused','A','CORP','ACTIVE',100),"
                + "(2000,'b@example.test','unused','B','CORP','ACTIVE',200),"
                + "(3000,'c@example.test','unused','C','CONSULTANT','ACTIVE',NULL)");
        db.update("INSERT INTO industry(code,name,scheme,energy_mode) VALUES('35111','Synthetic industry','KSIC11','none')");
        db.update("INSERT INTO site(id,org_id,name,industry_code,geom,area_ha,process_text) VALUES "
                + "(1,100,'Synthetic site','35111',ST_SetSRID(ST_MakePoint(127,35),4326),2.5,'old')");
        db.update("INSERT INTO table_version(id,kind,label,active,data_version,ref_date) VALUES "
                + "(100,'INDUSTRY_PRESSURE','Original pressures',true,'v1','2026-01-01'),"
                + "(200,'ISSUE_ACTIVITY','Original actions',true,'v1','2026-01-01')");
        for (int i = 1; i <= 13; i++) {
            String code = "P%02d".formatted(i);
            db.update("INSERT INTO pressure_type(code,name,driver,sort,scheme) VALUES(?,?,'Synthetic',?,'ENCORE')", code, code, i);
            db.update("INSERT INTO industry_pressure(version_id,industry_code,pressure_code,level,score) VALUES(100,'35111',?,'H',0.8)", code);
        }
        db.update("UPDATE industry_pressure SET level='L' WHERE pressure_code='P02'");
        db.update("UPDATE pressure_level SET score=CASE code WHEN 'VH' THEN 5 WHEN 'H' THEN 4 WHEN 'M' THEN 3 WHEN 'L' THEN 2 WHEN 'VL' THEN 1 ELSE 0 END");
        db.update("UPDATE location_level SET score=CASE code WHEN 'HIGH' THEN 3 WHEN 'MID' THEN 2 ELSE 0 END");
        db.update("INSERT INTO protected_kind(code,name,sort,sensitive_area,color,default_on,is_public) VALUES('TEST','Synthetic',1,true,'#123456',true,true)");
        db.update("INSERT INTO protected_area(name,kind,geom,source) VALUES('Synthetic','TEST',ST_Multi(ST_MakeEnvelope(126.999,34.999,127.001,35.001,4326)),'Synthetic')");
        db.update("INSERT INTO issue_type(code,name,pressure_codes,input_codes,scheme,sort) VALUES "
                + "('I1','First issue',ARRAY['P01']::varchar[],ARRAY[]::varchar[],'TEST',1),"
                + "('I2','Check issue',ARRAY['P02']::varchar[],ARRAY[]::varchar[],'TEST',2)");
        db.update("INSERT INTO activity_type(code,name,group_code,group_name,scheme,mitigation_step,difficulty,expected_effect,ecosystem,description,exec_available) VALUES "
                + "('A1','Original activity','G1','Original group','TEST','회피','낮음','높음','하천','Original description','확인 필요'),"
                + "('A2','Second activity','G2','Second group','TEST','저감','높음','보통','연안','Second description','가능'),"
                + "('A3','Unknown attributes','G3','Third group','TEST',NULL,NULL,NULL,NULL,NULL,NULL)");
        db.update("INSERT INTO issue_activity(version_id,issue_code,activity_code,fit_score) VALUES "
                + "(200,'I1','A1',0.8),(200,'I1','A2',0.7),(200,'I2','A1',0.8),(200,'I2','A3',0.6)");
        db.update("INSERT INTO app_setting(key,value) VALUES ('plan.paywall_enabled','false'),('plan.free.issue_groups','FIRST'),('plan.free.issue_limit','1') "
                + "ON CONFLICT(key) DO UPDATE SET value=EXCLUDED.value");
        SecurityContextHolder.getContext().setAuthentication(token(CORP));
    }

    @AfterEach void clearAuthentication() { SecurityContextHolder.clearContext(); }
    @AfterAll void cleanup() { db.execute("DROP SCHEMA " + SCHEMA + " CASCADE"); }

    long diagnose() { return assessments.saveAssessment(CORP, 1).id(); }
    JsonNode actions(long id, Actor actor, String sort) throws Exception {
        var response = mvc.perform(get("/api/v1/assessments/" + id + "/actions").param("sort", sort)
                .with(authentication(token(actor)))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString());
    }

    @Test void saves_full_activity_snapshot_and_exposes_frontend_contract() throws Exception {
        var run = mvc.perform(post("/api/v1/sites/1/assessments").with(authentication(token(CORP))))
                .andReturn().getResponse();
        assertThat(run.getStatus()).isEqualTo(201);
        var runBody = json.readTree(run.getContentAsString());
        assertThat(runBody.get("actionSnapshotAvailable").asBoolean()).isTrue();
        long id = runBody.get("id").asLong();
        JsonNode result = actions(id, CORP, "priority");
        assertThat(result.get("groups").size()).isEqualTo(3);
        assertThat(result.at("/groups/0/activities/0/name").asString()).isEqualTo("Original activity");
        assertThat(result.at("/groups/2/activities/0/difficulty").isNull()).isTrue();
        assertThat(result.toString()).doesNotContain("price", "cost", "amount");
        assertThat(db.queryForObject("SELECT count(*) FROM action_recommendation WHERE assessment_id=?", Long.class, id)).isEqualTo(3);
        assertThat(result.get("source").asString()).contains("Original actions", "v1", "2026-01-01");
        var latest = mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(token(CORP)))).andReturn().getResponse();
        assertThat(json.readTree(latest.getContentAsString()).get("actionSnapshotAvailable").asBoolean()).isTrue();
    }

    @Test void table_and_activity_updates_do_not_rewrite_old_recommendations() throws Exception {
        long old = diagnose();
        JsonNode original = actions(old, CORP, "priority");
        db.update("UPDATE table_version SET active=false WHERE id=200");
        db.update("INSERT INTO table_version(id,kind,label,active,data_version) VALUES(201,'ISSUE_ACTIVITY','New actions',true,'v2')");
        db.update("INSERT INTO issue_activity SELECT 201,issue_code,activity_code,fit_score,source FROM issue_activity WHERE version_id=200");
        db.update("UPDATE activity_type SET name='Changed name',group_name='Changed group',difficulty='높음',expected_effect='낮음',description='Changed description'");
        assertThat(actions(old, CORP, "priority")).isEqualTo(original);
        SecurityContextHolder.getContext().setAuthentication(token(CORP));
        long current = diagnose();
        assertThat(actions(current, CORP, "priority").toString()).contains("Changed name", "New actions").doesNotContain("Original activity");
        assertThat(actions(old, CORP, "priority")).isEqualTo(original);
    }

    @Test void no_snapshot_is_different_from_recorded_empty_recommendations() throws Exception {
        long id = diagnose();
        db.update("UPDATE assessment SET result_snapshot=result_snapshot-'recommendations' WHERE id=?", id);
        assertThat(actions(id, CORP, "priority").get("groups").isEmpty()).isTrue();
        assertThat(actions(id, CORP, "priority").get("source").asString()).contains("재진단");
        db.update("UPDATE assessment SET result_snapshot=jsonb_set(result_snapshot,'{recommendations}','[]'::jsonb) WHERE id=?", id);
        assertThat(actions(id, CORP, "priority").get("groups").isEmpty()).isTrue();
        assertThat(actions(id, CORP, "priority").get("source").asString()).doesNotContain("재진단");
    }

    @Test void null_legacy_snapshot_remains_readable_without_backfilling_current_actions() throws Exception {
        long id = diagnose();
        db.update("UPDATE assessment SET result_snapshot=NULL WHERE id=?", id);
        var latest = mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(token(CORP))))
                .andReturn().getResponse();
        assertThat(latest.getStatus()).isEqualTo(200);
        assertThat(json.readTree(latest.getContentAsString()).get("actionSnapshotAvailable").asBoolean()).isFalse();
        assertThat(actions(id, CORP, "priority").get("groups").isEmpty()).isTrue();
        assertThat(actions(id, CORP, "priority").get("source").asString()).contains("재진단");
        assertThat(db.queryForObject("SELECT result_snapshot IS NULL FROM assessment WHERE id=?", Boolean.class, id)).isTrue();
    }

    @Test void free_policy_hides_actual_group_contents_and_staff_can_read() throws Exception {
        long id = diagnose();
        db.update("UPDATE organization SET plan='FREE' WHERE id=100");
        db.update("UPDATE app_setting SET value='true' WHERE key='plan.paywall_enabled'");
        JsonNode limited = actions(id, CORP, "priority");
        assertThat(limited.get("groups").size()).isEqualTo(2);
        assertThat(limited.get("lockedGroups").asInt()).isEqualTo(1);
        assertThat(limited.get("lockedIssues").asInt()).isEqualTo(1);
        assertThat(limited.toString()).doesNotContain("Unknown attributes", "Third group");
        assertThat(actions(id, CONSULTANT, "priority").get("groups").size()).isEqualTo(3);
    }

    @Test void other_company_and_missing_assessment_are_404_and_bad_sort_is_400() throws Exception {
        long id = diagnose();
        assertThat(mvc.perform(get("/api/v1/assessments/" + id + "/actions").with(authentication(token(FOREIGN))))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/api/v1/assessments/999999/actions").with(authentication(token(CORP))))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/api/v1/assessments/" + id + "/actions").param("sort", "price").with(authentication(token(CORP))))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    @Test void changed_then_restored_input_stays_stale_until_a_new_diagnosis() throws Exception {
        long id = diagnose();
        JsonNode original = actions(id, CORP, "priority");
        db.update("UPDATE site SET process_text='changed' WHERE id=1");
        db.update("UPDATE site SET process_text='old' WHERE id=1");
        SecurityContextHolder.getContext().setAuthentication(token(CORP));
        assertThat(assessments.latest(CORP, 1).orElseThrow().stale()).isTrue();
        assertThat(actions(id, CORP, "priority")).isEqualTo(original);
        SecurityContextHolder.getContext().setAuthentication(token(CORP));
        diagnose();
        assertThat(assessments.latest(CORP, 1).orElseThrow().stale()).isFalse();
    }

    @Test void failed_recommendation_write_rolls_back_the_entire_diagnosis() {
        db.execute("ALTER TABLE action_recommendation ADD CONSTRAINT task58_reject_rank CHECK(rank<0)");
        try {
            assertThatThrownBy(this::diagnose).isInstanceOf(RuntimeException.class);
            assertThat(db.queryForObject("SELECT count(*) FROM assessment", Long.class)).isZero();
            assertThat(db.queryForObject("SELECT count(*) FROM action_recommendation", Long.class)).isZero();
        } finally {
            db.execute("ALTER TABLE action_recommendation DROP CONSTRAINT task58_reject_rank");
        }
    }

    @Test void accepts_current_context_and_keeps_general_inquiry_available_when_stale() throws Exception {
        long id = diagnose();
        var request = new java.util.LinkedHashMap<String, Object>(Map.of("type", "PROJECT", "siteId", 1,
                "activityGroup", "Original group", "contactName", "Synthetic contact", "email", "qa@example.test",
                "wishPeriod", "미정", "message", "Synthetic inquiry", "agree", true));
        request.put("assessmentId", id); request.put("issueCode", "I1"); request.put("activityCode", "A1");
        var created = mvc.perform(post("/api/v1/inquiries").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)).with(authentication(token(CORP)))).andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        assertThat(json.readTree(created.getContentAsString()).get("ticketNo").asString()).startsWith("TR-");
        db.update("UPDATE site SET process_text='changed' WHERE id=1");
        var rejected = mvc.perform(post("/api/v1/inquiries").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)).with(authentication(token(CORP)))).andReturn().getResponse();
        assertThat(rejected.getStatus()).isBetween(400, 499);
        request.put("activityGroup", null); request.remove("assessmentId"); request.remove("issueCode"); request.remove("activityCode");
        var general = mvc.perform(post("/api/v1/inquiries").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)).with(authentication(token(CORP)))).andReturn().getResponse();
        assertThat(general.getStatus()).isEqualTo(201);
        assertThat(db.queryForObject("SELECT count(*) FROM inquiry", Long.class)).isEqualTo(2);
    }

    @Test void inquiry_http_rejects_missing_consent_invalid_contact_and_foreign_site() throws Exception {
        var request = new java.util.LinkedHashMap<String, Object>(Map.of("type", "PROJECT", "siteId", 1,
                "contactName", "Synthetic contact", "email", "qa@example.test", "message", "Synthetic inquiry", "agree", false));
        assertThat(mvc.perform(post("/api/v1/inquiries").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)).with(authentication(token(CORP))))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
        request.put("agree", true); request.put("email", "invalid-address");
        assertThat(mvc.perform(post("/api/v1/inquiries").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)).with(authentication(token(CORP))))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
        request.put("email", "qa@example.test");
        assertThat(mvc.perform(post("/api/v1/inquiries").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)).with(authentication(token(FOREIGN))))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(post("/api/v1/inquiries").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request)).with(authentication(token(CONSULTANT))))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(db.queryForObject("SELECT count(*) FROM inquiry", Long.class)).isZero();
    }
}
