package kr.terre.renewal.docai;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.renewal.RenewalProperties;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

/** 실제 마이그레이션·저장소·작업 경로로 임대 복구를 검사한다. 문서·모델·운영 서버는 사용하지 않는다. */
@Tag("integration") @SpringBootTest @DirtiesContext @TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocOcrLeaseIntegrationTest {
    static final String SCHEMA = "renewal_ocr_lease_" + UUID.randomUUID().toString().replace("-", "");
    static final Actor CORP = new Actor(1000, "CORP", 100L, "PRO", "ocr-lease@example.invalid", "검증 담당", false);
    @Autowired JdbcTemplate db;
    @Autowired DocAnalysisRepository repo;
    @Autowired DocAnalysisService service;
    @Autowired DocOcrService ocr;
    @Autowired RenewalProperties properties;
    @Autowired ObjectMapper json;
    @Autowired AttachmentStore files;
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
        p.add("terre.storage.kind", () -> "local"); p.add("DOC_ANALYSIS_ENABLED", () -> true);
        p.add("OCR_WORKER_TOKEN", () -> "");
    }

    @BeforeEach void fixtures() {
        assertThat(db.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member,industry,indicator CASCADE");
        db.update("INSERT INTO organization(id,name,contract_status,plan) VALUES(100,'임대 검증 기업','ACTIVE','PRO')");
        db.update("INSERT INTO member(id,email,password_hash,name,role,status,org_id) VALUES(1000,'ocr-lease@example.invalid','unused','검증 담당','CORP','ACTIVE',100)");
        db.update("INSERT INTO site(id,org_id,name,geom) VALUES(1,100,'검증 사업장',ST_SetSRID(ST_MakePoint(127,35),4326))");
        db.update("INSERT INTO indicator(id,framework_code,code,name,evidence_rule,sort,active,site_scoped,input_type) VALUES(9101,'TNFD','TEST-OCR-LEASE','자료 입력','corp',990,true,true,'text')");
        db.update("INSERT INTO app_setting(key,value) VALUES('plan.paywall_enabled','false') ON CONFLICT(key) DO UPDATE SET value='false'");
        reset(screening);
        when(screening.relative(anyString())).thenAnswer(i -> i.getArgument(0));
        when(screening.ocr(anyString(), anyString(), anyInt())).thenReturn(json.readTree("{\"blocks\":[]}"));
        when(screening.ocrCheck(anyMap())).thenReturn(json.readTree("{\"results\":[{\"ordinal\":0,\"checkState\":\"OCR_MATCHED\",\"quote\":\"synthetic image quote\"}]}"));
    }

    @AfterAll void cleanup() { db.execute("DROP SCHEMA " + SCHEMA + " CASCADE"); }

    long run(String name) {
        long material = db.queryForObject("INSERT INTO rnw_material(org_id,site_id,kind,created_by,title) VALUES(100,1,'DOCUMENT',1000,?) RETURNING id", Long.class, name);
        long revision = db.queryForObject("INSERT INTO rnw_material_revision(material_id,revision_no,status,created_by) VALUES(?,1,'REGISTERED',1000) RETURNING id", Long.class, material);
        long file = db.queryForObject("INSERT INTO rnw_material_file(revision_id,role,file_name,mime,size_bytes,sha256,storage_path) VALUES(?,'ORIGINAL',?,'application/pdf',1,?,?) RETURNING id", Long.class,
                revision, name + ".pdf", "a".repeat(64), name + ".pdf");
        db.update("UPDATE rnw_material SET current_revision_id=? WHERE id=?", revision, material);
        long id = repo.insertRun(100, 1, material, file, "a".repeat(64), "TNFD", "[]", "b".repeat(64), "test", 1000);
        db.update("UPDATE rnw_doc_analysis SET status='SUCCEEDED',phase='DONE',page_count=1,finished_at=now() WHERE id=?", id);
        return id;
    }

    void page(long id, int page) {
        db.update("INSERT INTO rnw_doc_analysis_page(analysis_id,page,kind,images,ai_state,ocr_state) VALUES(?,?,'SCAN',1,'DONE','QUEUED')", id, page);
        db.update("INSERT INTO rnw_doc_analysis_unit(analysis_id,seq,first_page,last_page,status) VALUES(?,0,1,?,'DONE') ON CONFLICT DO NOTHING", id, page);
        db.update("UPDATE rnw_doc_analysis SET page_count=greatest(page_count,?) WHERE id=?", page, id);
    }

    void candidate(long id, int ordinal, int page, String source, String check) {
        db.update("INSERT INTO rnw_doc_analysis_candidate(analysis_id,ordinal,unit_seq,indicator_id,page,quote,statement_kind,source,check_state) VALUES(?,?,0,9101,?,'synthetic image quote','DOCUMENTED',?,?)", id, ordinal, page, source, check);
    }

    long job(long id, int page, String status, int attempts, boolean expired) {
        return db.queryForObject("""
                INSERT INTO rnw_doc_ocr_job(analysis_id,page,status,attempts,lease_token,lease_until)
                VALUES(?,?,?,?,?,now()+make_interval(secs=>?)) RETURNING id""", Long.class,
                id, page, status, attempts, UUID.randomUUID(), expired ? -1 : 600);
    }

    Map<String, Object> job(long job) { return db.queryForMap("SELECT * FROM rnw_doc_ocr_job WHERE id=?", job); }
    UUID lease(long job) { return (UUID) job(job).get("lease_token"); }
    String pageState(long id, int page) { return db.queryForObject("SELECT ocr_state FROM rnw_doc_analysis_page WHERE analysis_id=? AND page=?", String.class, id, page); }
    DocOcrService pullOcr() {
        var p = new RenewalProperties(properties.uploadDir(), properties.screeningUrl(), properties.llmModel(), true, "synthetic-worker-token");
        return new DocOcrService(repo, screening, p, json, files);
    }
    void complete(long job, UUID token) {
        ocr.complete(job, new DocOcrService.Result(token.toString(), true, json.createArrayNode(), null, 1));
    }

    @Test void schedulerExpiresOnlyAbandonedLastLeaseAndKeepsResultsAndOtherQueueProgress() {
        long a = run("abandoned"), b = run("healthy");
        page(a, 1); page(a, 2); page(b, 1);
        candidate(a, 0, 1, "IMAGE", "IMAGE_ONLY");
        candidate(a, 1, 1, "TEXT", "TEXT_MATCHED");
        candidate(a, 2, 2, "IMAGE", "OCR_MATCHED");
        candidate(a, 3, 1, "IMAGE", "IMAGE_ONLY"); repo.dismiss(a, 3, 1000L);
        candidate(b, 0, 1, "IMAGE", "IMAGE_ONLY");
        long abandoned = job(a, 1, "RUNNING", 3, true);
        long done = job(a, 2, "DONE", 1, true);
        db.update("UPDATE rnw_doc_analysis_page SET ocr_state='DONE' WHERE analysis_id=? AND page=2", a);
        long healthy = job(b, 1, "QUEUED", 0, false);
        db.update("INSERT INTO evidence(org_id,site_id,indicator_id,value_text,source_kind,verification,class,origin_key) VALUES(100,1,9101,'approved existing evidence','MANUAL','VERIFIED','CORP_INPUT','ocr-lease-preservation')");
        var before = repo.run(a).orElseThrow();
        var doneBefore = job(done);
        var evidenceBefore = db.queryForMap("SELECT * FROM evidence WHERE origin_key='ocr-lease-preservation'");

        new DocAnalysisWorker(repo, screening, ocr, properties, json).tick();

        assertThat(job(abandoned)).containsEntry("status", "FAILED").containsEntry("error_code", "OCR_LEASE_EXPIRED").containsEntry("attempts", 3);
        assertThat(job(abandoned).get("lease_token")).isNull();
        assertThat(job(abandoned).get("finished_at")).isNotNull();
        assertThat(pageState(a, 1)).isEqualTo("FAILED");
        assertThat(repo.candidates(a)).extracting(DocAnalysisRepository.Candidate::checkState)
                .containsExactly("OCR_FAILED", "TEXT_MATCHED", "OCR_MATCHED", "OCR_FAILED");
        assertThat(repo.candidates(a).get(3).dismissedAt()).isNotNull();
        assertThat(repo.run(a).orElseThrow()).isEqualTo(before);
        assertThat(job(done)).isEqualTo(doneBefore);
        assertThat(db.queryForMap("SELECT * FROM evidence WHERE origin_key='ocr-lease-preservation'")).isEqualTo(evidenceBefore);
        assertThat(job(healthy)).containsEntry("status", "DONE");
        assertThat(repo.candidates(b).get(0).checkState()).isEqualTo("OCR_MATCHED");
        var brief = service.detail(CORP, a).brief();
        assertThat(brief.status()).isEqualTo("SUCCEEDED");
        assertThat(brief.ocrPending()).isZero(); assertThat(brief.pagesFailed()).isZero();
        assertThat(brief.seen()).isFalse();
        assertThat(service.active(CORP)).anySatisfy(x -> {
            assertThat(x.id()).isEqualTo(a); assertThat(x.ocrPending()).isZero(); assertThat(x.seen()).isFalse();
        });
        verify(screening, times(1)).ocr("healthy.pdf", "a".repeat(64), 1);
    }

    @Test void scheduledRecoveryAlsoRunsWhenAnExternalWorkerOwnsTheQueue() {
        long a = run("pull-abandoned"), b = run("pull-waiting"); page(a, 1); page(b, 1);
        candidate(a, 0, 1, "IMAGE", "IMAGE_ONLY");
        long abandoned = job(a, 1, "RUNNING", 3, true), waiting = job(b, 1, "QUEUED", 0, false);
        pullOcr().runNext();
        assertThat(job(abandoned)).containsEntry("status", "FAILED");
        assertThat(pageState(a, 1)).isEqualTo("FAILED"); assertThat(repo.pendingOcr(a)).isZero();
        assertThat(job(waiting)).containsEntry("status", "QUEUED").containsEntry("attempts", 0);
        verify(screening, never()).ocr(anyString(), anyString(), anyInt());
    }

    @Test void externalClaimRecoversAbandonedLeaseAndReturnsTheNextJob() {
        long a = run("claim-abandoned"), b = run("claim-next"); page(a, 1); page(b, 1);
        long abandoned = job(a, 1, "RUNNING", 3, true), waiting = job(b, 1, "QUEUED", 0, false);
        var claimed = pullOcr().claim(false).orElseThrow();
        assertThat(claimed.id()).isEqualTo(waiting);
        assertThat(job(abandoned)).containsEntry("status", "FAILED");
        assertThat(repo.pendingOcr(a)).isZero();
        assertThat(job(waiting)).containsEntry("status", "RUNNING").containsEntry("attempts", 1);
    }

    @Test void recoveryDoesNotChangeReclaimableLiveQueuedCompletedOrFailedJobs() {
        long a = run("unaffected");
        String[] statuses = {"RUNNING", "RUNNING", "QUEUED", "DONE", "FAILED"};
        int[] attempts = {2, 3, 0, 3, 3};
        var before = new java.util.LinkedHashMap<Long, Map<String, Object>>();
        for (int i = 0; i < statuses.length; i++) {
            page(a, i + 1);
            long id = job(a, i + 1, statuses[i], attempts[i], i != 1);
            before.put(id, job(id));
        }
        assertThat(repo.expireOcrLeases()).isZero();
        before.forEach((id, snapshot) -> assertThat(job(id)).isEqualTo(snapshot));
        for (int page = 1; page <= statuses.length; page++) assertThat(pageState(a, page)).isEqualTo("QUEUED");
    }

    @Test void reclaimAndRecoveryBothRejectOldTokensWithoutOverwritingCurrentResults() {
        long a = run("reclaimed"); page(a, 1); candidate(a, 0, 1, "IMAGE", "IMAGE_ONLY");
        long id = job(a, 1, "RUNNING", 2, true); UUID old = lease(id);
        assertThat(repo.expireOcrLeases()).isZero();
        UUID current = UUID.randomUUID(); assertThat(repo.claimOcr(current, 600, false).orElseThrow().id()).isEqualTo(id);
        assertThat(repo.expireOcrLeases()).isZero();
        assertThat(repo.ocrSource(id, old)).isEmpty();
        assertThat(repo.completeOcr(id, old, true, "[]", null, 1)).isEmpty();
        assertThat(job(id)).containsEntry("lease_token", current).containsEntry("status", "RUNNING");
        db.update("UPDATE rnw_doc_ocr_job SET lease_until=now()-interval '1 second' WHERE id=?", id);
        assertThat(repo.expireOcrLeases()).isEqualTo(1);
        assertThatThrownBy(() -> complete(id, current)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(repo.ocrSource(id, current)).isEmpty();
        assertThat(job(id)).containsEntry("status", "FAILED").containsEntry("error_code", "OCR_LEASE_EXPIRED");
        assertThat(pageState(a, 1)).isEqualTo("FAILED");
        assertThat(repo.candidates(a).get(0).checkState()).isEqualTo("OCR_FAILED");
    }

    @Test void lateCompletionBeforeRecoveryKeepsItsSuccessfulPageAndCandidate() {
        long a = run("late-winner"); page(a, 1); candidate(a, 0, 1, "IMAGE", "IMAGE_ONLY");
        long id = job(a, 1, "RUNNING", 3, true);
        complete(id, lease(id));
        var completed = job(id);
        assertThat(repo.expireOcrLeases()).isZero();
        assertThat(job(id)).isEqualTo(completed).containsEntry("status", "DONE");
        assertThat(pageState(a, 1)).isEqualTo("DONE");
        assertThat(repo.candidates(a).get(0).checkState()).isEqualTo("OCR_MATCHED");
        assertThat(repo.pendingOcr(a)).isZero();
    }

    @Test void completionAndRecoveryRacingAlwaysLeaveOneConsistentFinalState() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try {
            for (int n = 0; n < 8; n++) {
                long a = run("race-" + n); page(a, 1); candidate(a, 0, 1, "IMAGE", "IMAGE_ONLY");
                long id = job(a, 1, "RUNNING", 3, true); UUID token = lease(id);
                var start = new CountDownLatch(1);
                var recovered = executor.submit(() -> { start.await(); return repo.expireOcrLeases(); });
                var completed = executor.submit(() -> {
                    start.await();
                    try { complete(id, token); return true; }
                    catch (ApiException e) { assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT); return false; }
                });
                start.countDown();
                int recoveredCount = recovered.get(10, TimeUnit.SECONDS);
                boolean won = completed.get(10, TimeUnit.SECONDS);
                assertThat(recoveredCount).isEqualTo(won ? 0 : 1);
                assertThat(job(id)).containsEntry("status", won ? "DONE" : "FAILED");
                assertThat(pageState(a, 1)).isEqualTo(won ? "DONE" : "FAILED");
                assertThat(repo.candidates(a).get(0).checkState()).isEqualTo(won ? "OCR_MATCHED" : "OCR_FAILED");
                assertThat(repo.pendingOcr(a)).isZero();
                assertThat(repo.run(a).orElseThrow().status()).isEqualTo("SUCCEEDED");
            }
        } finally { executor.shutdownNow(); }
    }

    @Test void recoveryRollsBackTheJobPageAndCandidateTogether() {
        long a = run("rollback"); page(a, 1); candidate(a, 0, 1, "IMAGE", "IMAGE_ONLY");
        long id = job(a, 1, "RUNNING", 3, true); UUID token = lease(id);
        // 실제 회수 트랜잭션의 마지막 갱신에서 실패시켜 앞선 작업·쪽 변경도 함께 롤백되는지 확인한다.
        db.execute("ALTER TABLE rnw_doc_analysis_candidate ADD CONSTRAINT synthetic_ocr_recovery_failure CHECK (check_state <> 'OCR_FAILED')");
        try {
            assertThatThrownBy(repo::expireOcrLeases).isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("synthetic_ocr_recovery_failure");
        } finally {
            db.execute("ALTER TABLE rnw_doc_analysis_candidate DROP CONSTRAINT synthetic_ocr_recovery_failure");
        }
        assertThat(job(id)).containsEntry("status", "RUNNING").containsEntry("lease_token", token);
        assertThat(job(id).get("finished_at")).isNull();
        assertThat(pageState(a, 1)).isEqualTo("QUEUED");
        assertThat(repo.candidates(a).get(0).checkState()).isEqualTo("IMAGE_ONLY");
        assertThat(repo.pendingOcr(a)).isEqualTo(1);
    }

    @Test void aLockedExpiredJobDoesNotBlockAnotherJobAndIsRecoveredOnTheNextTick() throws Exception {
        long a = run("locked"), b = run("not-locked"); page(a, 1); page(b, 1);
        long abandoned = job(a, 1, "RUNNING", 3, true), waiting = job(b, 1, "QUEUED", 0, false);
        try (Connection connection = db.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var lock = connection.prepareStatement("SELECT id FROM rnw_doc_ocr_job WHERE id=? FOR UPDATE")) {
                lock.setLong(1, abandoned);
                try (var rows = lock.executeQuery()) { assertThat(rows.next()).isTrue(); }
                assertThat(repo.expireOcrLeases()).isZero();
                assertThat(pullOcr().claim(false).orElseThrow().id()).isEqualTo(waiting);
            } finally { connection.rollback(); }
        }
        assertThat(repo.expireOcrLeases()).isEqualTo(1);
        assertThat(repo.pendingOcr(a)).isZero();
        assertThat(job(waiting)).containsEntry("status", "RUNNING");
    }

    @Test void aNormalOcrUnavailableReplyStillEndsOnTheFirstAttempt() {
        long a = run("unavailable"); page(a, 1); candidate(a, 0, 1, "IMAGE", "IMAGE_ONLY");
        long id = job(a, 1, "QUEUED", 0, false);
        when(screening.ocr(anyString(), anyString(), anyInt())).thenThrow(new DocScreeningClient.ScreeningFailure(503, "OCR_UNAVAILABLE"));
        ocr.runNext();
        assertThat(job(id)).containsEntry("status", "FAILED").containsEntry("error_code", "OCR_UNAVAILABLE").containsEntry("attempts", 1);
        assertThat(repo.pendingOcr(a)).isZero(); assertThat(pageState(a, 1)).isEqualTo("FAILED");
        assertThat(repo.candidates(a).get(0).checkState()).isEqualTo("OCR_FAILED");
        assertThat(repo.run(a).orElseThrow().status()).isEqualTo("SUCCEEDED");
    }
}
