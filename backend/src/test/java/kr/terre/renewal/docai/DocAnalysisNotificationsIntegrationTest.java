package kr.terre.renewal.docai;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** 실제 마이그레이션·HTTP 권한·PostGIS 저장소로 알림만 정리되는지 확인한다. 파일·외부 AI·공유 DB는 사용하지 않는다. */
@Tag("integration") @SpringBootTest @AutoConfigureMockMvc @DirtiesContext @TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocAnalysisNotificationsIntegrationTest {
    static final String SCHEMA = "renewal_notifications_" + UUID.randomUUID().toString().replace("-", "");
    static final String API = "/api/v1/renewal/analyses";
    static final Actor CORP = new Actor(1000, "CORP", 100L, "PRO", "notifications@example.invalid", "합성 담당", false);
    @Autowired JdbcTemplate db;
    @Autowired DocAnalysisRepository repo;
    @Autowired DocAnalysisService service;
    @Autowired MockMvc mvc;
    @MockitoBean TokenStore tokens;
    @MockitoBean DocScreeningClient screening;
    @MockitoBean DocAnalysisWorker scheduledWorker;

    @DynamicPropertySource static void isolated(DynamicPropertyRegistry p) {
        String url = System.getenv("RENEWAL_AUX_JDBC_URL");
        if (url == null) url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_(?:renewal|tiles)_test(?:\\?.*)?"))
            throw new IllegalStateException("A dedicated local/CI renewal or tiles test database is required");
        final String testUrl = url;
        p.add("spring.datasource.url", () -> testUrl + (testUrl.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        p.add("spring.flyway.schemas", () -> SCHEMA); p.add("spring.flyway.default-schema", () -> SCHEMA);
        p.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        p.add("terre.company-dir", () -> Path.of("build", SCHEMA, "empty-company").toAbsolutePath().toString());
        p.add("terre.company-mapping-file", () -> ""); p.add("terre.admin-password", () -> "");
        p.add("terre.upload-dir", () -> Path.of("build", SCHEMA, "uploads").toAbsolutePath().toString());
        p.add("terre.storage.kind", () -> "local"); p.add("DOC_ANALYSIS_ENABLED", () -> true); p.add("OCR_WORKER_TOKEN", () -> "");
    }

    @BeforeEach void fixtures() {
        assertThat(db.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member,industry,indicator CASCADE");
        db.update("INSERT INTO organization(id,name,contract_status,plan) VALUES(100,'합성 기업 A','ACTIVE','PRO'),(200,'합성 기업 B','ACTIVE','PRO')");
        db.update("""
                INSERT INTO member(id,email,password_hash,name,role,status,org_id) VALUES
                (1000,'notifications@example.invalid','unused','합성 담당','CORP','ACTIVE',100),
                (2000,'notifications-b@example.invalid','unused','다른 담당','CORP','ACTIVE',200),
                (3000,'notifications-c@example.invalid','unused','컨설턴트','CONSULTANT','ACTIVE',NULL),
                (4000,'notifications-a@example.invalid','unused','관리자','ADMIN','ACTIVE',NULL)
                """);
        db.update("INSERT INTO site(id,org_id,name,geom) VALUES(1,100,'합성 사업장 A',ST_SetSRID(ST_MakePoint(127,35),4326)),(2,200,'합성 사업장 B',ST_SetSRID(ST_MakePoint(128,36),4326))");
        db.update("INSERT INTO indicator(id,framework_code,code,name,evidence_rule,sort,active,site_scoped,input_type) VALUES(9101,'TNFD','TEST-NOTIFY','합성 자료 입력','corp',990,true,true,'text')");
        db.update("INSERT INTO app_setting(key,value) VALUES('plan.paywall_enabled','false') ON CONFLICT(key) DO UPDATE SET value='false'");
    }

    @AfterAll void cleanup() { db.execute("DROP SCHEMA " + SCHEMA + " CASCADE"); }

    record Fixture(long id, long material, long file) {}

    Fixture run(long org, String name, String status) {
        long site = org == 100 ? 1 : 2, member = org == 100 ? 1000 : 2000;
        long material = db.queryForObject("INSERT INTO rnw_material(org_id,site_id,kind,created_by,title) VALUES(?,?,'DOCUMENT',?,?) RETURNING id", Long.class, org, site, member, name);
        long revision = db.queryForObject("INSERT INTO rnw_material_revision(material_id,revision_no,status,created_by) VALUES(?,1,'REGISTERED',?) RETURNING id", Long.class, material, member);
        long file = db.queryForObject("INSERT INTO rnw_material_file(revision_id,role,file_name,mime,size_bytes,sha256,storage_path) VALUES(?,'ORIGINAL',?,'application/pdf',1,?,?) RETURNING id", Long.class,
                revision, name + ".pdf", "a".repeat(64), name + ".pdf");
        db.update("UPDATE rnw_material SET current_revision_id=? WHERE id=?", revision, material);
        long id = repo.insertRun(org, site, material, file, "a".repeat(64), "TNFD", "[]", "b".repeat(64), "test", member);
        db.update("UPDATE rnw_doc_analysis SET status=?,phase=?,page_count=1,finished_at=CASE WHEN ? IN ('QUEUED','RUNNING') THEN NULL ELSE now() END WHERE id=?",
                status, List.of("QUEUED", "RUNNING").contains(status) ? "AI" : "DONE", status, id);
        db.update("INSERT INTO rnw_doc_analysis_page(analysis_id,page,kind,images,ai_state,ocr_state) VALUES(?,1,'SCAN',1,'DONE','NONE')", id);
        db.update("INSERT INTO rnw_doc_analysis_unit(analysis_id,seq,first_page,last_page,status) VALUES(?,0,1,1,'DONE')", id);
        db.update("INSERT INTO rnw_doc_analysis_candidate(analysis_id,ordinal,unit_seq,indicator_id,page,quote,statement_kind,source,check_state) VALUES(?,0,0,9101,1,'합성 원문 인용','DOCUMENTED','TEXT','TEXT_MATCHED')", id);
        return new Fixture(id, material, file);
    }

    void pending(Fixture f, String status) {
        db.update("INSERT INTO rnw_doc_ocr_job(analysis_id,page,status) VALUES(?,1,?)", f.id(), status);
    }
    boolean seen(Fixture f) { return db.queryForObject("SELECT seen_at IS NOT NULL FROM rnw_doc_analysis WHERE id=?", Boolean.class, f.id()); }
    RequestPostProcessor user(long id, String role) {
        return jwt().jwt(j -> j.subject(Long.toString(id))).authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_" + role));
    }
    Map<String, Long> rowCounts() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (String table : List.of("rnw_material", "rnw_material_revision", "rnw_material_file", "rnw_doc_analysis", "rnw_doc_analysis_page", "rnw_doc_analysis_unit", "rnw_doc_analysis_candidate", "rnw_doc_ocr_job"))
            result.put(table, db.queryForObject("SELECT count(*) FROM " + table, Long.class));
        return result;
    }

    @Test void viewedCompletedNotificationStaysGoneButDocumentHistoryAndCandidateRemain() throws Exception {
        var f = run(100, "seen", "SUCCEEDED"); var before = rowCounts();
        assertThat(service.active(CORP)).extracting(DocAnalysisViews.Brief::id).contains(f.id());
        mvc.perform(post(API + "/" + f.id() + "/seen").with(user(1000, "CORP"))).andExpect(status().isNoContent());
        for (int i = 0; i < 3; i++) assertThat(service.active(CORP)).extracting(DocAnalysisViews.Brief::id).doesNotContain(f.id());
        assertThat(seen(f)).isTrue(); assertThat(rowCounts()).isEqualTo(before);
        assertThat(service.ofMaterial(CORP, f.material())).extracting(DocAnalysisViews.Brief::id).contains(f.id());
        assertThat(repo.candidates(f.id())).singleElement().satisfies(c -> assertThat(c.quote()).isEqualTo("합성 원문 인용"));
        assertThat(db.queryForObject("SELECT file_name FROM rnw_material_file WHERE id=?", String.class, f.file())).isEqualTo("seen.pdf");
    }

    @Test void readingOrClearingCannotHideQueuedRunningOcrOrUncheckedImageWork() throws Exception {
        var queued = run(100, "queued", "QUEUED"); var running = run(100, "running", "RUNNING");
        var ocrQueued = run(100, "ocr-queued", "SUCCEEDED"); pending(ocrQueued, "QUEUED");
        var ocrRunning = run(100, "ocr-running", "PARTIAL"); pending(ocrRunning, "RUNNING");
        var image = run(100, "image-only", "PARTIAL");
        db.update("UPDATE rnw_doc_analysis_candidate SET source='IMAGE',check_state='IMAGE_ONLY' WHERE analysis_id=?", image.id());
        for (var f : List.of(queued, running, ocrQueued, ocrRunning, image)) {
            mvc.perform(post(API + "/" + f.id() + "/seen").with(user(1000, "CORP"))).andExpect(status().isNoContent());
            assertThat(seen(f)).isFalse();
        }
        assertThat(service.clearNotifications(CORP)).isZero();
        assertThat(service.active(CORP)).extracting(DocAnalysisViews.Brief::id).containsExactlyInAnyOrder(queued.id(), running.id(), ocrQueued.id(), ocrRunning.id(), image.id());
    }

    @Test void bulkClearIncludesOffscreenCompletedNotificationsOnlyAndKeepsAllStoredRows() throws Exception {
        for (int i = 0; i < 15; i++) run(100, "finished-" + i, i % 2 == 0 ? "SUCCEEDED" : "FAILED");
        var running = run(100, "still-running", "RUNNING"); var other = run(200, "other-org", "SUCCEEDED");
        var old = run(100, "older-notification", "PARTIAL"); db.update("UPDATE rnw_doc_analysis SET finished_at=now()-interval '4 days' WHERE id=?", old.id());
        var archived = run(100, "archived", "SUCCEEDED"); db.update("UPDATE rnw_material SET archived_at=now() WHERE id=?", archived.material());
        var before = rowCounts(); assertThat(service.active(CORP)).hasSize(10);
        mvc.perform(post(API + "/notifications/clear?orgId=200").with(user(1000, "CORP")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.cleared").value(15));
        assertThat(service.active(CORP)).extracting(DocAnalysisViews.Brief::id).containsExactly(running.id());
        assertThat(seen(other)).isFalse(); assertThat(seen(old)).isFalse(); assertThat(seen(archived)).isFalse();
        assertThat(rowCounts()).isEqualTo(before); assertThat(service.clearNotifications(CORP)).isZero();
    }

    @Test void oldBusyWorkHasPriorityOverTenRecentCompletedNotifications() {
        var running = run(100, "old-running", "RUNNING");
        var image = run(100, "old-image", "SUCCEEDED");
        db.update("UPDATE rnw_doc_analysis_candidate SET source='IMAGE',check_state='IMAGE_ONLY' WHERE analysis_id=?", image.id());
        db.update("UPDATE rnw_doc_analysis SET created_at=now()-interval '5 days',finished_at=now()-interval '5 days',seen_at=now() WHERE id IN (?,?)", running.id(), image.id());
        for (int i = 0; i < 12; i++) run(100, "new-done-" + i, "SUCCEEDED");
        var active = service.active(CORP); assertThat(active).hasSize(10);
        assertThat(active.subList(0, 2)).extracting(DocAnalysisViews.Brief::id).containsExactlyInAnyOrder(running.id(), image.id());
    }

    @Test void rolesAndOtherEnterpriseCannotClearAnotherCompanyNotification() throws Exception {
        var own = run(100, "own", "SUCCEEDED"); var other = run(200, "other", "SUCCEEDED");
        mvc.perform(post(API + "/" + other.id() + "/seen").with(user(1000, "CORP"))).andExpect(status().isNotFound());
        mvc.perform(post(API + "/notifications/clear").with(user(3000, "CONSULTANT"))).andExpect(status().isForbidden());
        mvc.perform(post(API + "/notifications/clear").with(user(4000, "ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(post(API + "/notifications/clear")).andExpect(status().isUnauthorized());
        assertThat(seen(own)).isFalse(); assertThat(seen(other)).isFalse();
    }

    @Test void finishedOcrAndDismissedImageCandidateCanBeTidiedWithoutRemovingHistory() {
        var finished = run(100, "ocr-finished", "PARTIAL"); pending(finished, "DONE");
        var dismissed = run(100, "dismissed-image", "SUCCEEDED");
        db.update("UPDATE rnw_doc_analysis_candidate SET source='IMAGE',check_state='IMAGE_ONLY',dismissed_at=now(),dismissed_by=1000 WHERE analysis_id=?", dismissed.id());
        assertThat(service.clearNotifications(CORP)).isEqualTo(2);
        assertThat(service.active(CORP)).isEmpty(); assertThat(seen(finished)).isTrue(); assertThat(seen(dismissed)).isTrue();
        assertThat(repo.ofMaterial(finished.material())).hasSize(1); assertThat(repo.candidates(dismissed.id())).hasSize(1);
    }
}
