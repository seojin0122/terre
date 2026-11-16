package kr.terre.renewal.docai;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import jakarta.persistence.EntityManager;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.renewal.RenewalProperties;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

/** Real migrations/repository and worker; synthetic metadata and screening replies, no source files/models. */
@Tag("integration") @SpringBootTest @AutoConfigureMockMvc @DirtiesContext @TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocAnalysisRetryIntegrationTest {
    static final String SCHEMA = "renewal_retry_" + UUID.randomUUID().toString().replace("-", "");
    static final Actor CORP = new Actor(1000, "CORP", 100L, "PRO", "retry@example.invalid", "검증 담당", false);
    @Autowired JdbcTemplate db;
    @Autowired DocAnalysisRepository repo;
    @Autowired DocAnalysisService service;
    @Autowired DocOcrService ocr;
    @Autowired RenewalProperties properties;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired EntityManager entityManager;
    @MockitoSpyBean IndicatorInputService approvalDefinitions;
    @Autowired kr.terre.renewal.material.MaterialController materialController;
    @Autowired kr.terre.global.storage.AttachmentStore files;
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
        db.update("INSERT INTO organization(id,name,contract_status,plan) VALUES(100,'작업 검증 기업','ACTIVE','PRO')");
        db.update("INSERT INTO member(id,email,password_hash,name,role,status,org_id) VALUES(1000,'retry@example.invalid','unused','검증 담당','CORP','ACTIVE',100)");
        db.update("INSERT INTO site(id,org_id,name,geom) VALUES(1,100,'검증 사업장',ST_SetSRID(ST_MakePoint(127,35),4326))");
        db.update("INSERT INTO indicator(id,framework_code,code,name,evidence_rule,sort,active,site_scoped,input_type) VALUES(9101,'TNFD','TEST-RETRY','자료 입력','corp',990,true,true,'text')");
        db.update("INSERT INTO app_setting(key,value) VALUES('plan.paywall_enabled','false') ON CONFLICT(key) DO UPDATE SET value='false'");
        reset(screening);
        reset(approvalDefinitionSpy());
        when(screening.relative(anyString())).thenAnswer(i -> i.getArgument(0));
    }

    @AfterAll void cleanup() { db.execute("DROP SCHEMA " + SCHEMA + " CASCADE"); }

    record Document(long material, long revision, long file) {}

    Document document(long org, long site, String kind, String name) {
        long material = db.queryForObject("INSERT INTO rnw_material(org_id,site_id,kind,created_by,title) VALUES(?,?,?,1000,?) RETURNING id",
                Long.class, org, site, kind, name);
        long revision = db.queryForObject("INSERT INTO rnw_material_revision(material_id,revision_no,status,created_by) VALUES(?,1,'REGISTERED',1000) RETURNING id", Long.class, material);
        long file = db.queryForObject("INSERT INTO rnw_material_file(revision_id,role,file_name,mime,size_bytes,sha256,storage_path) VALUES(?,'ORIGINAL',?,'application/pdf',1,?,?) RETURNING id", Long.class,
                revision, name + ".pdf", "a".repeat(64), name + ".pdf");
        db.update("UPDATE rnw_material SET current_revision_id=? WHERE id=?", revision, material);
        return new Document(material, revision, file);
    }

    long run(String name) {
        var d = document(100, 1, "DOCUMENT", name);
        return repo.insertRun(100, 1, d.material(), d.file(), "a".repeat(64), "TNFD", "[]", "b".repeat(64), "test", 1000);
    }

    private static final String API = "/api/v1/renewal";

    private RequestPostProcessor user(long id, String role) {
        return jwt().jwt(j -> j.subject(Long.toString(id)))
                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_" + role));
    }

    private void assignments() {
        db.update("""
                INSERT INTO member(id,email,password_hash,name,role,status,org_id) VALUES
                (1001,'assigned@example.invalid','unused','담당 컨설턴트','CONSULTANT','ACTIVE',NULL),
                (1002,'other@example.invalid','unused','다른 컨설턴트','CONSULTANT','ACTIVE',NULL)
                """);
        db.update("INSERT INTO organization(id,name,contract_status,plan) VALUES(200,'다른 기업','ACTIVE','PRO')");
        db.update("""
                INSERT INTO admin_region(code,name,full_name,level,geom,source)
                SELECT code,code,code,'EMD',ST_GeomFromText('MULTIPOLYGON(((127 35,128 35,128 36,127 36,127 35)))',4326),'test'
                FROM (VALUES ('1101000100'),('1101000200')) AS regions(code) ON CONFLICT DO NOTHING
                """);
        db.update("UPDATE site SET region_code='1101000100' WHERE id=1");
        db.update("""
                INSERT INTO site(id,org_id,name,geom,region_code) VALUES
                (2,100,'다른 읍면동',ST_SetSRID(ST_MakePoint(127,35),4326),'1101000200'),
                (3,200,'다른 기업 사업장',ST_SetSRID(ST_MakePoint(127,35),4326),'1101000100')
                """);
        db.update("""
                INSERT INTO customer_project(id,org_id,region_code,start_month,created_by) VALUES
                (10,100,'1101000100','2026-11',1001),(11,100,'1101000200','2026-11',1001),
                (20,200,'1101000100','2026-11',1002),(21,100,'1101000100','2026-11',1002),
                (30,100,'1101000100','2026-11',NULL),(31,100,'1101000100','2026-11',1001)
                """);
        db.update("INSERT INTO org_framework(org_id,framework_code) VALUES(100,'TNFD') ON CONFLICT DO NOTHING");
    }

    private String material(Document d) { return API + "/site-materials/" + d.material(); }
    private String analysis(Document d) { return API + "/materials/" + d.material(); }

    private org.springframework.test.web.servlet.ResultActions share(Document d, Long project) throws Exception {
        return mvc.perform(put(material(d) + "/consultant-share").with(user(1000, "CORP"))
                .contentType("application/json").content("""
                        {"revisionId":%d,"projectId":%s}
                        """.formatted(d.revision(), project)));
    }

    private org.springframework.test.web.servlet.ResultActions request(Document d, long file, long userId, String role) throws Exception {
        return mvc.perform(post(analysis(d) + "/analyses").with(user(userId, role))
                .contentType("application/json").content("""
                        {"framework":"TNFD","fileId":%d}
                        """.formatted(file)));
    }

    @Test void assignedConsultantRequestsAndReadsOnlySharedCurrentDocument() throws Exception {
        assignments();
        var allowed = document(100, 1, "DOCUMENT", "shared");
        var restricted = document(100, 1, "DOCUMENT", "private");
        share(allowed, 10L).andExpect(status().isOk());
        var c = user(1001, "CONSULTANT");
        inspection("shared");
        when(screening.render(eq("shared.pdf"), anyString(), eq(1), eq(1600))).thenReturn(new byte[]{1, 2, 3});
        mvc.perform(get(API + "/projects/10/analysis-documents").with(c))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(allowed.material()));
        mvc.perform(get(API + "/doc-sources").param("siteId", "1").with(c))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fileId").value(allowed.file()));
        mvc.perform(get(material(allowed)).with(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$.editable").value(false)).andExpect(jsonPath("$.files[0].uploadId").isEmpty());
        mvc.perform(get(analysis(allowed) + "/pages-info").param("fileId", Long.toString(allowed.file())).with(c))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pageCount").value(1));
        mvc.perform(get(analysis(allowed) + "/analysis-frameworks").with(c))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].code").value("TNFD"));
        mvc.perform(get(analysis(allowed) + "/analysis-targets").param("framework", "TNFD").with(c))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(9101));
        request(allowed, restricted.file(), 1001, "CONSULTANT").andExpect(status().isBadRequest());
        request(allowed, allowed.file(), 1001, "CONSULTANT").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.brief.status").value("QUEUED"));
        long id = db.queryForObject("SELECT id FROM rnw_doc_analysis WHERE material_id=?", Long.class, allowed.material());
        String run = API + "/analyses/" + id;
        when(screening.unit(anyMap())).thenReturn(json.readTree("""
                {"status":"DONE","candidates":[{"indicatorId":9101,"page":1,"quote":"synthetic candidate","statementKind":"DOCUMENTED"}]}
                """));
        worker().tick(); worker().tick(); worker().tick();
        mvc.perform(get(run).with(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates[0].quote").value("synthetic candidate"));
        mvc.perform(get(run + "/pages/1").with(c)).andExpect(status().isOk()).andExpect(content().bytes(new byte[]{1, 2, 3}));
        byte[] original = "%PDF-1.4 synthetic original".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        var stored = files.save(100, "pdf", new java.io.ByteArrayInputStream(original));
        db.update("UPDATE rnw_material_file SET storage_path=? WHERE id=?", stored.storagePath(), allowed.file());
        String rawFile = API + "/site-materials/files/" + allowed.file() + "/content";
        var stream = mvc.perform(get(rawFile).with(c))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(stream)).andExpect(status().isOk()).andExpect(content().bytes(original));
        mvc.perform(post(run + "/candidates/0/dismiss").with(c)).andExpect(status().isForbidden());
        mvc.perform(post(run + "/retry").with(c)).andExpect(status().isForbidden());
        mvc.perform(delete(material(allowed) + "/permanent").with(c)).andExpect(status().isForbidden());
        mvc.perform(put(material(allowed) + "/consultant-share").with(c)
                .contentType("application/json").content("{\"revisionId\":1}")).andExpect(status().isForbidden());
        mvc.perform(get(run).with(user(1002, "CONSULTANT"))).andExpect(status().isNotFound());
        request(allowed, allowed.file(), 1000, "CORP").andExpect(status().isAccepted());
        long companyRun = db.queryForObject("""
                SELECT id FROM rnw_doc_analysis WHERE material_id=? AND requested_by=1000
                """, Long.class, allowed.material());
        mvc.perform(get(API + "/analyses/" + companyRun).with(c)).andExpect(status().isNotFound());
        mvc.perform(get(analysis(allowed) + "/analyses").with(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get(API + "/doc-sources").param("siteId", "1").with(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].lastAnalysisId").value(id));
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_doc_analysis WHERE material_id=?", Integer.class, allowed.material())).isEqualTo(2);
        db.update("UPDATE customer_project SET created_by=NULL WHERE id=10");
        mvc.perform(get(API + "/projects/10/analysis-documents").with(c)).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(analysis(allowed) + "/analyses").with(c)).andExpect(status().isNotFound());
        mvc.perform(get(run).with(c)).andExpect(status().isNotFound());
        mvc.perform(get(run + "/pages/1").with(c)).andExpect(status().isNotFound());
        mvc.perform(get(rawFile).with(c)).andExpect(status().isNotFound());
        mvc.perform(get(run).with(user(1000, "CORP"))).andExpect(status().isOk());
        share(allowed, 31L).andExpect(status().isOk());
        mvc.perform(get(run).with(c)).andExpect(status().isNotFound());
        mvc.perform(get(analysis(allowed) + "/analyses").with(c)).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(API + "/doc-sources").param("siteId", "1").with(c)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].lastAnalysisId").isEmpty());
        request(allowed, allowed.file(), 1001, "CONSULTANT").andExpect(status().isAccepted());
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_doc_analysis WHERE material_id=?", Integer.class, allowed.material())).isEqualTo(3);
        verify(screening, times(1)).render(anyString(), anyString(), anyInt(), anyInt());
    }

    @Test void consultantCanAnalyzeOpenCompanyWideTnfdButCannotApproveItOrOverwriteCompanyInput() throws Exception {
        assignments();
        // 운영 TNFD처럼 사업장별 기업 입력 항목이 없어도 공통 미충족 항목을 분석할 수 있어야 한다.
        db.update("UPDATE indicator SET site_scoped=false,code='TNFD-GovernanceA-1',name='이사회 감독' WHERE id=9101");
        db.update("""
                INSERT INTO indicator(id,framework_code,code,name,evidence_rule,sort,active,site_scoped,input_type) VALUES
                (9102,'TNFD','TNFD-GovernanceB-1','이미 입력한 경영진 역할','corp',991,true,false,'text'),
                (9103,'TNFD','TNFD-TestAuto','자동 판정','diag',992,true,false,'auto')
                """);
        mvc.perform(put(API + "/evidence/indicators/9102").with(user(1000, "CORP"))
                        .contentType("application/json").content("{\"valueText\":\"기업이 직접 작성한 역할\"}"))
                .andExpect(status().isOk());
        String existingInput = db.queryForObject("SELECT to_jsonb(e)::text FROM evidence e WHERE org_id=100 AND indicator_id=9102", String.class);
        var allowed = document(100, 1, "DOCUMENT", "company-common");
        var unshared = document(100, 1, "DOCUMENT", "company-common-private");
        share(allowed, 10L).andExpect(status().isOk());
        var consultant = user(1001, "CONSULTANT");
        mvc.perform(get(analysis(allowed) + "/analysis-targets").param("framework", "TNFD").with(consultant))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(9101));
        mvc.perform(get(analysis(unshared) + "/analysis-targets").param("framework", "TNFD").with(consultant))
                .andExpect(status().isNotFound());
        mvc.perform(get(analysis(allowed) + "/analysis-targets").param("framework", "TNFD").with(user(1002, "CONSULTANT")))
                .andExpect(status().isNotFound());
        for (long rejectedId : List.of(9102L, 9103L)) {
            mvc.perform(post(analysis(allowed) + "/analyses").with(consultant).contentType("application/json")
                            .content("{\"framework\":\"TNFD\",\"indicatorIds\":[" + rejectedId + "],\"fileId\":" + allowed.file() + "}"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get(analysis(allowed) + "/analysis-targets").param("framework", "GRI101").with(consultant))
                .andExpect(status().isBadRequest());
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_doc_analysis", Integer.class)).isZero();
        verify(screening, never()).unit(anyMap());

        inspection("company-common");
        request(allowed, allowed.file(), 1001, "CONSULTANT").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.indicators[0].siteScoped").value(false));
        long id = db.queryForObject("SELECT id FROM rnw_doc_analysis WHERE material_id=?", Long.class, allowed.material());
        when(screening.unit(anyMap())).thenReturn(json.readTree("""
                {"status":"DONE","candidates":[{"indicatorId":9101,"page":1,"quote":"공통 이사회 감독 설명","statementKind":"DOCUMENTED","checkState":"TEXT_MATCHED"}]}
                """));
        worker().tick(); worker().tick(); worker().tick();
        mvc.perform(get(API + "/analyses/" + id).with(consultant)).andExpect(status().isOk())
                .andExpect(jsonPath("$.brief.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.candidates[0].quote").value("공통 이사회 감독 설명"));
        // 분석·검토 권한은 늘려도 기업 공통 근거를 대신 승인·저장하는 권한은 늘리지 않는다.
        mvc.perform(post(API + "/analyses/" + id + "/candidates/0/approve").with(consultant))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANDIDATE_APPROVAL_BLOCKED"));
        assertThat(db.queryForObject("SELECT to_jsonb(e)::text FROM evidence e WHERE org_id=100 AND indicator_id=9102", String.class))
                .isEqualTo(existingInput);
        assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE org_id=100 AND indicator_id=9101", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_evidence_source", Integer.class)).isZero();
        assertThat(repo.candidates(id)).allMatch(c -> c.approvedAt() == null);
        share(allowed, null).andExpect(status().isOk());
        mvc.perform(get(API + "/analyses/" + id).with(consultant)).andExpect(status().isNotFound());
    }

    @Test void consultantCanAnalyzeOnlyAssignedSharedCurrentImagesWithAFramework() throws Exception {
        assignments();
        var image = document(100, 1, "DOCUMENT", "shared-image");
        var pdf = document(100, 1, "DOCUMENT", "shared-pdf");
        // 현재 일반 문서 판에 이미지가 실제로 등록된 상태를 합성 메타데이터로 준비한다.
        db.update("UPDATE rnw_material_file SET file_name='shared-image.png',mime='image/png',storage_path='shared-image.png' WHERE id=?", image.file());
        share(image, 10L).andExpect(status().isOk());
        share(pdf, 10L).andExpect(status().isOk());

        mvc.perform(get(API + "/doc-sources").param("siteId", "1").param("includeImages", "true")
                        .with(user(1000, "CORP")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.fileId == " + image.file() + ")].mime")
                        .value(org.hamcrest.Matchers.hasItem("image/png")));
        // 파일 형식만 넓히며 기존 담당 프로젝트·현재 공유 판 권한은 그대로 적용한다.
        mvc.perform(get(API + "/doc-sources").param("siteId", "1").param("includeImages", "true")
                        .with(user(1001, "CONSULTANT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.fileId == " + image.file() + ")].mime")
                        .value(org.hamcrest.Matchers.hasItem("image/png")));
        mvc.perform(post(analysis(image) + "/analyses").with(user(1001, "CONSULTANT"))
                        .contentType("application/json").content("{\"fileId\":" + image.file() + "}"))
                .andExpect(status().isBadRequest());
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_doc_analysis WHERE file_id=?", Integer.class, image.file())).isZero();
        request(image, image.file(), 1002, "CONSULTANT").andExpect(status().isNotFound());
        request(image, image.file(), 1001, "CONSULTANT").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.brief.framework").value("TNFD"));
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_doc_analysis WHERE file_id=?", Integer.class, image.file())).isOne();
        verify(screening, never()).inspect(anyString(), anyString());
        verify(screening, never()).unit(anyMap());
        verify(screening, never()).ocr(anyString(), anyString(), anyInt());
        verify(screening, never()).ocr(anyString(), anyString(), anyInt(), anyString());
    }

    @Test void restrictedKindAndWrongProjectCannotOpenDocumentsAndRevokedQueueStopsBeforeScreening() throws Exception {
        assignments();
        var allowed = document(100, 1, "DOCUMENT", "allowed");
        var survey = document(100, 1, "POST_EIA", "survey");
        var ibat = document(100, 1, "IBAT", "ibat");
        var wwf = document(100, 1, "WWF_BRF", "wwf");
        var elsewhere = document(100, 2, "DOCUMENT", "elsewhere");
        var otherCompany = document(200, 3, "DOCUMENT", "other");
        for (long id : List.of(11L, 20L, 30L)) share(allowed, id).andExpect(status().isBadRequest());
        var c = user(1001, "CONSULTANT");
        for (var doc : List.of(survey, ibat, wwf, elsewhere, otherCompany, allowed)) {
            mvc.perform(get(material(doc)).with(c)).andExpect(status().isNotFound());
            mvc.perform(get(analysis(doc) + "/pages-info").with(c)).andExpect(status().isNotFound());
            request(doc, doc.file(), 1001, "CONSULTANT").andExpect(status().isNotFound());
        }
        for (var doc : List.of(survey, ibat, wwf)) share(doc, 10L).andExpect(status().isNotFound());
        for (long id : List.of(11L, 20L, 21L, 30L))
            mvc.perform(get(API + "/projects/" + id + "/analysis-documents").with(c)).andExpect(status().isOk()).andExpect(content().json("[]"));
        share(allowed, 10L).andExpect(status().isOk());
        db.update("UPDATE rnw_material_file SET mime='application/octet-stream' WHERE id=?", allowed.file());
        mvc.perform(get(analysis(allowed) + "/pages-info").with(c)).andExpect(status().isNotFound());
        request(allowed, allowed.file(), 1001, "CONSULTANT").andExpect(status().isBadRequest());
        db.update("UPDATE rnw_material_file SET mime='application/pdf' WHERE id=?", allowed.file());
        request(allowed, allowed.file(), 1001, "CONSULTANT").andExpect(status().isAccepted());
        share(allowed, null).andExpect(status().isOk());
        worker().tick();
        verify(screening, never()).inspect(anyString(), anyString());
        verify(screening, never()).unit(anyMap());
        assertThat(db.queryForObject("SELECT error_code FROM rnw_doc_analysis WHERE material_id=?", String.class, allowed.material()))
                .isEqualTo("DOCUMENT_ACCESS_REVOKED");
        share(allowed, 10L).andExpect(status().isOk());
        request(allowed, allowed.file(), 1001, "CONSULTANT").andExpect(status().isAccepted());
    }

    @Test void oldRevisionAndItsRunStayPrivateAfterTheReplacementIsShared() throws Exception {
        assignments();
        var old = document(100, 1, "DOCUMENT", "old");
        share(old, 10L).andExpect(status().isOk());
        request(old, old.file(), 1001, "CONSULTANT").andExpect(status().isAccepted());
        long id = db.queryForObject("SELECT id FROM rnw_doc_analysis WHERE material_id=?", Long.class, old.material());
        long next = db.queryForObject("""
                INSERT INTO rnw_material_revision(material_id,revision_no,status) VALUES(?,2,'REGISTERED') RETURNING id
                """, Long.class, old.material());
        db.update("UPDATE rnw_material SET current_revision_id=? WHERE id=?", next, old.material());
        var c = user(1001, "CONSULTANT");
        mvc.perform(get(material(old)).with(c)).andExpect(status().isNotFound());
        share(old, 10L).andExpect(status().isConflict());
        share(new Document(old.material(), next, 0), 10L).andExpect(status().isOk());
        mvc.perform(get(material(old)).param("revision", "1").with(c)).andExpect(status().isNotFound());
        mvc.perform(get(API + "/site-materials/files/" + old.file() + "/content").with(c)).andExpect(status().isNotFound());
        mvc.perform(get(API + "/analyses/" + id).with(c)).andExpect(status().isNotFound());
        mvc.perform(get(analysis(old) + "/analyses").with(c)).andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test void imageEvidenceWaitsForOcrThenCreatesVerifiedCandidatesWithoutChangingLegacyHistory() {
        assignments();
        var d = imageDocument("image-evidence", "image/jpeg");
        long legacy = service.request(CORP, d.material(), new DocAnalysisService.RequestBody(null, null, d.file())).brief().id();
        var oldJob = ocr.claim(true).orElseThrow();
        ocr.complete(oldJob.id(), new DocOcrService.Result(oldJob.lease(), true, imageBlocks(), null, 1));
        String oldRow = db.queryForObject("SELECT to_jsonb(a)::text FROM rnw_doc_analysis a WHERE id=?", String.class, legacy);
        String oldOcr = repo.ocrBlocks(legacy, 1).orElseThrow();

        var request = new DocAnalysisService.RequestBody("TNFD", List.of(9101L), d.file());
        long id = service.request(CORP, d.material(), request).brief().id();
        assertThat(id).isNotEqualTo(legacy);
        assertThat(service.request(CORP, d.material(), request).brief().id()).isEqualTo(id);
        assertThat(repo.run(id).orElseThrow().analyzerVersion()).endsWith(":image-evidence-v2");
        var v2 = repo.run(id).orElseThrow();
        String hash = db.queryForObject("SELECT defs_hash FROM rnw_doc_analysis WHERE id=?", String.class, id);
        long v1 = repo.insertRun(100, 1, d.material(), d.file(), v2.fileSha256(), "TNFD", v2.indicatorDefs(), hash,
                v2.analyzerVersion().replace(":image-evidence-v2", ":image-evidence-v1"), 1000);
        db.update("UPDATE rnw_doc_analysis SET status='NO_EVIDENCE',phase='DONE',finished_at=now() WHERE id=?", v1);
        String v1Row = db.queryForObject("SELECT to_jsonb(a)::text FROM rnw_doc_analysis a WHERE id=?", String.class, v1);
        assertThat(service.request(CORP, d.material(), request).brief().id()).isEqualTo(id);
        imageInspection(d, "image/jpeg");
        var w = withoutOcr(); w.tick(); w.tick();
        assertThat(repo.run(id).orElseThrow().status()).isEqualTo("RUNNING");
        verify(screening, never()).unit(anyMap());
        assertThat(repo.claimOcr(UUID.randomUUID(), 600, false)).isEmpty(); // old worker must not claim a TNFD image
        var imageJob = ocr.claim(true).orElseThrow();
        assertThat(imageJob.mime()).isEqualTo("image/jpeg");
        ocr.complete(imageJob.id(), new DocOcrService.Result(imageJob.lease(), true, imageBlocks(), null, 1));
        when(screening.unit(anyMap())).thenReturn(json.readTree("""
                {"status":"DONE","candidates":[{"indicatorId":9101,"page":1,"quote":"실제 원문 근거","valueText":"실제 원문 근거","statementKind":"DOCUMENTED","source":"IMAGE","checkState":"IMAGE_ONLY","measurements":[],"ranges":[],"regions":[],"reviewNotes":[]}],"usage":{}}
                """));
        when(screening.ocrCheck(anyMap())).thenReturn(json.readTree("""
                {"results":[{"ordinal":0,"checkState":"OCR_MATCHED","regions":[[0.1,0.2,0.8,0.3]],"reviewNotes":[]}]}
                """));
        due(id); w.tick(); ocr.apply(id, 1); w.tick();
        verify(screening).unit(argThat(body -> "image/jpeg".equals(body.get("mime")) && imageBlocks().equals(body.get("ocrBlocks"))));
        assertThat(repo.run(id).orElseThrow().status()).isEqualTo("SUCCEEDED");
        assertThat(repo.candidates(id)).hasSize(1);
        assertThat(repo.candidates(id).get(0).checkState()).isEqualTo("OCR_MATCHED");
        assertThat(repo.candidates(id).get(0).approvedAt()).isNull();
        assertThat(db.queryForObject("SELECT count(*) FROM evidence", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT to_jsonb(a)::text FROM rnw_doc_analysis a WHERE id=?", String.class, legacy)).isEqualTo(oldRow);
        assertThat(repo.ocrBlocks(legacy, 1)).contains(oldOcr);
        assertThat(db.queryForObject("SELECT to_jsonb(a)::text FROM rnw_doc_analysis a WHERE id=?", String.class, v1)).isEqualTo(v1Row);
        assertThat(service.detail(CORP, legacy).imageBlocks()).isEqualTo(imageBlocks());
        when(screening.render(anyString(), anyString(), eq(1), eq(1600), eq("image/jpeg"))).thenReturn(new byte[]{1, 2});
        assertThat(service.page(CORP, id, 1)).containsExactly((byte)1, (byte)2);
    }

    @Test void failedImageOcrCanRetryWithoutReplacingItsRunOrExistingHistory() {
        assignments(); var d = imageDocument("image-retry", "image/png");
        long id = service.request(CORP, d.material(), new DocAnalysisService.RequestBody("TNFD", List.of(9101L), d.file())).brief().id();
        imageInspection(d, "image/png"); var w = withoutOcr(); w.tick();
        var job = ocr.claim(true).orElseThrow();
        ocr.complete(job.id(), new DocOcrService.Result(job.lease(), false, null, "OCR_UNAVAILABLE", 1));
        w.tick(); w.tick();
        assertThat(repo.run(id).orElseThrow().status()).isEqualTo("FAILED");
        verify(screening, never()).unit(anyMap());
        service.retry(CORP, id);
        assertThat(repo.run(id).orElseThrow().status()).isEqualTo("QUEUED");
        assertThat(db.queryForObject("SELECT status FROM rnw_doc_ocr_job WHERE analysis_id=?", String.class, id)).isEqualTo("QUEUED");
        var retried = ocr.claim(true).orElseThrow();
        assertThat(retried.id()).isEqualTo(job.id());
        ocr.complete(retried.id(), new DocOcrService.Result(retried.lease(), true, json.readTree("[]"), null, 1));
        when(screening.unit(anyMap())).thenReturn(json.readTree("{\"status\":\"NO_EVIDENCE\",\"candidates\":[]}"));
        w.tick(); w.tick();
        assertThat(repo.run(id).orElseThrow().status()).isEqualTo("NO_EVIDENCE");
        assertThat(repo.run(id).orElseThrow().attempts()).isEqualTo(2);
    }

    @Test void approvedSharedImageEvidenceRemainsVisibleOnlyToTheAssignedConsultant() throws Exception {
        assignments(); var d = imageDocument("image-approval", "image/png"); share(d, 10L).andExpect(status().isOk());
        var consultant = new Actor(1001, "CONSULTANT", null, "FREE", "assigned@example.invalid", "담당 컨설턴트", false);
        long id = service.request(consultant, d.material(), new DocAnalysisService.RequestBody("TNFD", List.of(9101L), d.file())).brief().id();
        UUID lease = UUID.randomUUID(); assertThat(repo.claim(lease, 900)).contains(id);
        assertThat(repo.saveInspection(id, lease, 1, 0, 1,
                List.of(new DocAnalysisRepository.Page(1,"SCAN",0,1,"WAIT","DONE",null)), List.of(new int[]{0,1,1}))).isTrue();
        assertThat(repo.saveUnit(id, lease, 0, "DONE", null, "{}", 1,
                List.of(new DocAnalysisRepository.NewCandidate(9101,1,"확인된 이미지 원문",null,"확인된 이미지 원문","DOCUMENTED",null,null,
                        "[]","[]","IMAGE","OCR_MATCHED","[[0.1,0.2,0.8,0.3]]","[]")),0,0,0,"DONE",null)).isTrue();
        repo.finish(id, lease, "SUCCEEDED", null);
        service.approve(consultant, id, 0);
        assertThat(repo.candidates(id).get(0).approvedAt()).isNotNull();
        assertThat(db.queryForMap("""
                SELECT e.value_text,u.mime,s.material_file_id,s.page_ref FROM evidence e JOIN upload u ON u.id=e.upload_id
                JOIN rnw_evidence_source s ON s.upload_id=u.id WHERE e.indicator_id=9101
                """)).containsEntry("value_text", "확인된 이미지 원문").containsEntry("mime", "image/png")
                .containsEntry("material_file_id", d.file()).containsEntry("page_ref", "1쪽");
        mvc.perform(get(API + "/reports/summary").param("framework", "TNFD").param("scopeSiteId", "1").param("orgId", "100")
                        .with(user(1001, "CONSULTANT"))).andExpect(status().isOk());
        mvc.perform(get(API + "/reports/summary").param("framework", "TNFD").param("scopeSiteId", "1").param("orgId", "100")
                        .with(user(1002, "CONSULTANT"))).andExpect(status().isForbidden());
        share(d, null).andExpect(status().isOk());
        mvc.perform(get(API + "/reports/summary").param("framework", "TNFD").param("scopeSiteId", "1").param("orgId", "100")
                        .with(user(1001, "CONSULTANT"))).andExpect(status().isForbidden());
    }

    @Test void revokedImageOcrBeforeAnyCandidatesOnlyResumesAfterExplicitAuthorizedRequest() throws Exception {
        assignments(); var d = imageDocument("image-share", "image/png"); share(d, 10L).andExpect(status().isOk());
        var consultant = new Actor(1001, "CONSULTANT", null, "FREE", "assigned@example.invalid", "담당 컨설턴트", false);
        var req = new DocAnalysisService.RequestBody("TNFD", List.of(9101L), d.file());
        long id = service.request(consultant, d.material(), req).brief().id();
        imageInspection(d, "image/png"); withoutOcr().tick();
        var job = ocr.claim(true).orElseThrow();
        share(d, null).andExpect(status().isOk());
        assertThat(repo.ocrSource(job.id(), UUID.fromString(job.lease()))).isEmpty();
        assertThatThrownBy(() -> ocr.complete(job.id(), new DocOcrService.Result(job.lease(), false, null, "DOCUMENT_ACCESS_REVOKED", 1)))
                .isInstanceOf(RuntimeException.class);
        withoutOcr().tick();
        assertThat(repo.run(id).orElseThrow().errorCode()).isEqualTo("DOCUMENT_ACCESS_REVOKED");
        assertThatThrownBy(() -> service.request(consultant, d.material(), req)).isInstanceOf(RuntimeException.class);
        share(d, 10L).andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT status FROM rnw_doc_ocr_job WHERE id=?", String.class, job.id())).isEqualTo("FAILED");
        assertThat(service.request(consultant, d.material(), req).brief().id()).isEqualTo(id);
        assertThat(db.queryForObject("SELECT status FROM rnw_doc_ocr_job WHERE id=?", String.class, job.id())).isEqualTo("QUEUED");
        assertThat(repo.candidates(id)).isEmpty();
    }

    private Document imageDocument(String name, String mime) {
        var d = document(100, 1, "DOCUMENT", name);
        String filename = name + ("image/jpeg".equals(mime) ? ".jpg" : ".png");
        db.update("UPDATE rnw_material_file SET file_name=?,mime=?,storage_path=? WHERE id=?", filename, mime, filename, d.file());
        return d;
    }

    private tools.jackson.databind.JsonNode imageBlocks() {
        return json.readTree("[{\"text\":\"실제 원문 근거\",\"region\":[0.1,0.2,0.8,0.3],\"confidence\":0.98}]");
    }

    private void imageInspection(Document d, String mime) {
        when(screening.inspect(anyString(), eq("a".repeat(64)), eq(mime))).thenReturn(json.readTree("{\"pageCount\":1,\"pages\":[{\"page\":1,\"kind\":\"SCAN\",\"chars\":0,\"images\":1}]}"));
    }

    void due(long id) { db.update("UPDATE rnw_doc_analysis SET next_retry_at=now()-interval '1 second' WHERE id=?", id); }
    int failures(long id) { return db.queryForObject("SELECT automatic_failures FROM rnw_doc_analysis WHERE id=?", Integer.class, id); }
    DocAnalysisWorker worker() { return new DocAnalysisWorker(repo, screening, ocr, properties, json); }
    DocAnalysisWorker withoutOcr() { return new DocAnalysisWorker(repo, screening, mock(DocOcrService.class), properties, json); }
    void inspection(String name) {
        when(screening.inspect(eq(name + ".pdf"), anyString())).thenReturn(json.readTree("{\"pageCount\":1,\"pages\":[{\"page\":1,\"kind\":\"TEXT\",\"chars\":100,\"images\":0}]}"));
    }
    void timeout(String name) {
        when(screening.inspect(eq(name + ".pdf"), anyString())).thenThrow(new DocScreeningClient.ScreeningFailure(504, "ANALYSIS_TIMEOUT"));
    }

    @Test void ocrWorkerLosesLeasedAndQueuedSourceAfterUnsharing() throws Exception {
        assignments();
        var document = document(100, 1, "DOCUMENT", "ocr-shared");
        share(document, 10L).andExpect(status().isOk());
        request(document, document.file(), 1001, "CONSULTANT").andExpect(status().isAccepted());
        long id = db.queryForObject("SELECT id FROM rnw_doc_analysis WHERE material_id=?", Long.class, document.material());
        repo.enqueueOcr(id, 1);
        var leased = repo.claimOcr(UUID.randomUUID(), 600).orElseThrow();
        assertThat(repo.ocrSource(leased.id(), leased.lease()).map(DocAnalysisRepository.OcrSource::storagePath)).contains("ocr-shared.pdf");
        repo.enqueueOcr(id, 2);
        share(document, null).andExpect(status().isOk());
        assertThat(repo.ocrSource(leased.id(), leased.lease())).isEmpty();
        assertThatThrownBy(() -> ocr.complete(leased.id(), new DocOcrService.Result(
                leased.lease().toString(), true, json.readTree("[{\"text\":\"late OCR\",\"region\":[0,0,1,1]}]"), null, 2)))
                .isInstanceOfSatisfying(kr.terre.renewal.common.ApiException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT));
        assertThat(repo.ocrBlocks(id, 1)).isEmpty();
        assertThat(db.queryForObject("SELECT error_code FROM rnw_doc_ocr_job WHERE id=?", String.class, leased.id()))
                .isEqualTo("DOCUMENT_ACCESS_REVOKED");
        assertThat(repo.claimOcr(UUID.randomUUID(), 600)).isEmpty();
        assertThat(db.queryForObject("SELECT status FROM rnw_doc_ocr_job WHERE analysis_id=? AND page=2", String.class, id))
                .isEqualTo("FAILED");
    }

    @Test void revokingAssignmentWhileTheModelRunsDiscardsLateCandidatesAndFacts() throws Exception {
        assignments();
        var d = document(100, 1, "DOCUMENT", "late-model");
        share(d, 10L).andExpect(status().isOk());
        request(d, d.file(), 1001, "CONSULTANT").andExpect(status().isAccepted());
        long id = db.queryForObject("SELECT id FROM rnw_doc_analysis WHERE material_id=?", Long.class, d.material());
        inspection("late-model");
        when(screening.unit(anyMap())).thenAnswer(call -> {
            db.update("UPDATE customer_project SET created_by=1002 WHERE id=10");
            return json.readTree("""
                    {"status":"DONE","facts":{"text":"late facts"},"candidates":[{"indicatorId":9101,"page":1,"quote":"late candidate"}]}
                    """);
        });
        var worker = worker();
        worker.tick();
        worker.tick();
        assertThat(repo.run(id).orElseThrow().errorCode()).isEqualTo("DOCUMENT_ACCESS_REVOKED");
        assertThat(repo.candidates(id)).isEmpty();
        assertThat(repo.nextUnit(id)).get().extracting(DocAnalysisRepository.Unit::facts).isNull();
        mvc.perform(get(API + "/analyses/" + id).with(user(1001, "CONSULTANT"))).andExpect(status().isNotFound());
    }

    @Test void rawPdfStreamRechecksBeforeSendingBytes() throws Exception {
        assignments();
        var d = document(100, 1, "DOCUMENT", "late-stream");
        share(d, 10L).andExpect(status().isOk());
        var stored = files.save(100, "pdf", new java.io.ByteArrayInputStream(new byte[]{1, 2, 3}));
        db.update("UPDATE rnw_material_file SET storage_path=? WHERE id=?", stored.storagePath(), d.file());
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("synthetic")
                .header("alg", "none").subject("1001").build();
        var security = org.springframework.security.core.context.SecurityContextHolder.getContext();
        var previous = security.getAuthentication();
        try {
            security.setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt));
            var stream = materialController.content(d.file(), false).getBody();
            share(d, null).andExpect(status().isOk());
            var bytes = new java.io.ByteArrayOutputStream();
            assertThatThrownBy(() -> stream.writeTo(bytes)).isInstanceOfSatisfying(kr.terre.renewal.common.ApiException.class,
                    e -> assertThat(e.getStatus()).isEqualTo(org.springframework.http.HttpStatus.NOT_FOUND));
            assertThat(bytes.toByteArray()).isEmpty();
        } finally {
            security.setAuthentication(previous);
        }
    }

    @Test void externalOcrSourceSendsNoBytesIfUnsharedWhileOpeningStorage() throws Exception {
        assignments();
        var d = document(100, 1, "DOCUMENT", "ocr-stream");
        var stored = files.save(100, "pdf", new java.io.ByteArrayInputStream(new byte[]{1, 2, 3}));
        db.update("UPDATE rnw_material_file SET storage_path=? WHERE id=?", stored.storagePath(), d.file());
        share(d, 10L).andExpect(status().isOk());
        request(d, d.file(), 1001, "CONSULTANT").andExpect(status().isAccepted());
        long id = db.queryForObject("SELECT id FROM rnw_doc_analysis WHERE material_id=?", Long.class, d.material());
        repo.enqueueOcr(id, 1);
        var job = repo.claimOcr(UUID.randomUUID(), 600).orElseThrow();
        var storage = mock(kr.terre.global.storage.AttachmentStore.class);
        var workerProps = new RenewalProperties("unused", "http://127.0.0.1:1", "unused", true, "synthetic-ocr-token");
        var controller = new DocAnalysisController(null, service, new DocOcrService(repo, screening, workerProps, json, storage));
        when(storage.open(stored.storagePath())).thenAnswer(call -> files.open(stored.storagePath()));
        var bytes = new java.io.ByteArrayOutputStream();
        controller.ocrSource("synthetic-ocr-token", job.lease().toString(), job.id()).getBody().writeTo(bytes);
        assertThat(bytes.toByteArray()).containsExactly(1, 2, 3);

        doAnswer(call -> {
            var copy = files.open(stored.storagePath());
            share(d, null).andExpect(status().isOk());
            return copy;
        }).when(storage).open(stored.storagePath());
        var stream = controller.ocrSource("synthetic-ocr-token", job.lease().toString(), job.id()).getBody();
        bytes.reset();
        assertThatThrownBy(() -> stream.writeTo(bytes)).isInstanceOfSatisfying(kr.terre.renewal.common.ApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT));
        assertThat(bytes.toByteArray()).isEmpty();

        share(d, 10L).andExpect(status().isOk());
        doAnswer(call -> {
            var copy = files.open(stored.storagePath());
            db.update("UPDATE rnw_doc_ocr_job SET lease_until=now()-interval '1 second' WHERE id=?", job.id());
            return copy;
        }).when(storage).open(stored.storagePath());
        var workerMvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new kr.terre.renewal.common.RenewalExceptionHandler()).build();
        var response = workerMvc.perform(get(API + "/internal/ocr/" + job.id() + "/source")
                        .header("X-OCR-Worker-Token", "synthetic-ocr-token").header("X-OCR-Lease", job.lease().toString()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted()).andReturn();
        assertThat(response.getResponse().getContentAsByteArray()).isEmpty();
        workerMvc.perform(asyncDispatch(response)).andExpect(status().isConflict());
    }

    @Test void assignedConsultantApprovalAppearsInTheCompanyReportWithSourceAndApprover() throws Exception {
        assignments();
        var d = document(100, 1, "DOCUMENT", "approval");
        long id = approvalRun(d, """
                {"indicatorId":9101,"page":1,"quote":"문서에서 확인한 실제 복원 조치","statementKind":"DOCUMENTED"}
                """);
        String endpoint = API + "/analyses/" + id + "/candidates/0/approve";
        String reports = API + "/reports/summary";
        var consultantReport = get(reports).param("framework", "TNFD").param("scopeSiteId", "1").param("orgId", "100")
                .with(user(1001, "CONSULTANT"));
        mvc.perform(consultantReport).andExpect(status().isOk());
        mvc.perform(post(endpoint).with(user(1002, "CONSULTANT"))).andExpect(status().isNotFound());
        mvc.perform(post(endpoint).with(user(1000, "CORP"))).andExpect(status().isForbidden());
        mvc.perform(put(API + "/evidence/indicators/9101").param("orgId", "100").param("siteId", "1")
                .with(user(1001, "CONSULTANT")).contentType("application/json").content("{\"valueText\":\"임의 입력\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(endpoint).with(user(1001, "CONSULTANT"))).andExpect(status().isNoContent());
        var approval = db.queryForMap("""
                SELECT approved_by,approved_at FROM rnw_doc_analysis_candidate WHERE analysis_id=? AND ordinal=0
                """, id);
        assertThat(approval).containsEntry("approved_by", 1001L).hasEntrySatisfying("approved_at", v -> assertThat(v).isNotNull());
        mvc.perform(post(endpoint).with(user(1001, "CONSULTANT"))).andExpect(status().isNoContent());
        assertThat(db.queryForMap("SELECT approved_by,approved_at FROM rnw_doc_analysis_candidate WHERE analysis_id=? AND ordinal=0", id))
                .isEqualTo(approval);
        assertThat(db.queryForMap("""
                SELECT e.verification,e.source_label,s.material_file_id,s.page_ref
                FROM evidence e JOIN rnw_evidence_source s ON s.org_id=e.org_id AND s.indicator_id=e.indicator_id AND s.site_key=e.site_id
                WHERE e.org_id=100 AND e.site_id=1 AND e.indicator_id=9101 AND e.origin_key='manual'
                """)).containsEntry("verification", "PREDICTED").containsEntry("material_file_id", d.file())
                .containsEntry("page_ref", "1쪽").hasEntrySatisfying("source_label",
                        v -> assertThat(v.toString()).contains("approval.pdf", "담당 컨설턴트"));
        mvc.perform(get(API + "/analyses/" + id).with(user(1001, "CONSULTANT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.candidates[0].approvedAt").isNotEmpty());
        mvc.perform(get(API + "/reports/summary").param("framework", "TNFD").param("scopeSiteId", "1").with(user(1000, "CORP")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.indicators[?(@.indicatorId == 9101)].status").value(org.hamcrest.Matchers.hasItem("FULFILLED")))
                .andExpect(jsonPath("$.indicators[?(@.indicatorId == 9101)].evidence[*].valueText")
                        .value(org.hamcrest.Matchers.hasItem("문서에서 확인한 실제 복원 조치")));
        mvc.perform(consultantReport).andExpect(status().isOk())
                .andExpect(jsonPath("$.indicators[?(@.indicatorId == 9101)].evidence[*].valueText")
                        .value(org.hamcrest.Matchers.hasItem("문서에서 확인한 실제 복원 조치")))
                .andExpect(jsonPath("$.indicators[?(@.indicatorId == 9101)].evidence[*].pageRef")
                        .value(org.hamcrest.Matchers.hasItem("1쪽")));
        mvc.perform(get(reports).param("framework", "TNFD").param("orgId", "100").with(user(1001, "CONSULTANT")))
                .andExpect(status().isOk());
        mvc.perform(get(reports).param("framework", "TNFD").param("scopeSiteId", "1").param("orgId", "100")
                        .with(user(1002, "CONSULTANT")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REPORT_PRIVATE_EVIDENCE"));
        Long uploadId = db.queryForObject("SELECT upload_id FROM rnw_evidence_source WHERE indicator_id=9101", Long.class);
        var principal = new kr.terre.global.security.actor.Actor(1001,
                kr.terre.global.security.actor.MemberRole.CONSULTANT, null);
        var token = new kr.terre.global.security.actor.ActorAuthenticationToken(
                org.springframework.security.oauth2.jwt.Jwt.withTokenValue("isolated-http").header("alg", "none").subject("1001").build(),
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_CONSULTANT")), principal);
        mvc.perform(get(API + "/uploads/" + uploadId + "/file")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(token)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("UPLOAD_NOT_FOUND"));

        db.update("UPDATE customer_project SET created_by=1002 WHERE id=10");
        mvc.perform(consultantReport).andExpect(status().isForbidden());
        mvc.perform(get(reports).param("framework", "TNFD").param("scopeSiteId", "1").param("orgId", "100")
                        .with(user(1002, "CONSULTANT")))
                .andExpect(status().isOk());
        db.update("UPDATE customer_project SET created_by=1001 WHERE id=10");
        share(d, 31L).andExpect(status().isOk());
        mvc.perform(consultantReport).andExpect(status().isForbidden());
        share(d, 10L).andExpect(status().isOk());

        share(d, null).andExpect(status().isOk());
        mvc.perform(consultantReport).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REPORT_PRIVATE_EVIDENCE"));
        mvc.perform(post(endpoint).with(user(1001, "CONSULTANT"))).andExpect(status().isNotFound());
        share(d, 10L).andExpect(status().isOk());

        long newRevision = db.queryForObject("""
                INSERT INTO rnw_material_revision(material_id,revision_no,status,created_by,consultant_project_id)
                VALUES(?,2,'REGISTERED',1000,10) RETURNING id
                """, Long.class, d.material());
        db.update("UPDATE rnw_material SET current_revision_id=? WHERE id=?", newRevision, d.material());
        mvc.perform(consultantReport).andExpect(status().isForbidden());
        mvc.perform(get(API + "/reports/summary").param("framework", "TNFD").param("scopeSiteId", "1").with(user(1000, "CORP")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.indicators[?(@.indicatorId == 9101)].status").value(org.hamcrest.Matchers.hasItem("FULFILLED")));
    }

    @Test void consultantExportKeepsApprovalAccessUntilTheEvidenceChangesOrTheShareIsRevoked() throws Exception {
        assignments();
        var d = document(100, 1, "DOCUMENT", "approved-export");
        long id = approvalRun(d, """
                {"indicatorId":9101,"page":1,"quote":"원문에서 확인한 복원 조치","statementKind":"DOCUMENTED"}
                """);
        var consultant = user(1001, "CONSULTANT");
        mvc.perform(post(API + "/analyses/" + id + "/candidates/0/approve").with(consultant))
                .andExpect(status().isNoContent());
        String exports = API + "/reports/exports";
        var response = mvc.perform(post(exports).param("orgId", "100").with(consultant)
                        .contentType("application/json").content("""
                                {"framework":"TNFD","format":"XLSX","scopeSiteId":1}
                                """))
                .andExpect(status().isAccepted()).andReturn().getResponse();
        String job = exports + "/" + json.readTree(response.getContentAsString()).path("id").asLong();
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
        String exportStatus;
        do {
            var statusResponse = mvc.perform(get(job).with(consultant)).andExpect(status().isOk()).andReturn().getResponse();
            exportStatus = json.readTree(statusResponse.getContentAsString()).path("status").asString();
            if (!List.of("DONE", "FAILED").contains(exportStatus)) Thread.sleep(50);
        } while (!List.of("DONE", "FAILED").contains(exportStatus) && System.nanoTime() < deadline);
        assertThat(exportStatus).isEqualTo("DONE");
        assertThat(mvc.perform(get(job + "/file").with(consultant)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray()).isNotEmpty();

        share(d, null).andExpect(status().isOk());
        mvc.perform(get(job + "/file").with(consultant)).andExpect(status().isNotFound());
        share(d, 10L).andExpect(status().isOk());
        mvc.perform(get(job).with(consultant)).andExpect(status().isOk());

        mvc.perform(put(API + "/evidence/indicators/9101").param("siteId", "1").with(user(1000, "CORP"))
                        .contentType("application/json").content("""
                                {"valueText":"기업 담당자가 나중에 직접 입력한 내용"}
                                """))
                .andExpect(status().isOk());
        mvc.perform(get(job + "/file").with(consultant)).andExpect(status().isNotFound());
        mvc.perform(get(job + "/file").with(user(1000, "CORP"))).andExpect(status().isOk());
        mvc.perform(get(API + "/reports/summary").param("orgId", "100").param("framework", "TNFD").param("scopeSiteId", "1")
                        .with(consultant))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REPORT_PRIVATE_EVIDENCE"));
    }

    @Test void consultantCannotApproveUnconfirmedOrOutOfScopeCandidatesOrOverwriteCompanyInput() throws Exception {
        assignments();
        var d = document(100, 1, "DOCUMENT", "approval-boundary");
        long id = approvalRun(d, """
                {"indicatorId":9101,"page":1,"quote":"정상 후보","statementKind":"DOCUMENTED"},
                {"indicatorId":9101,"page":1,"quote":"다음 연도 계획","statementKind":"PLANNED"},
                {"indicatorId":9101,"page":1,"quote":"대조하지 못한 OCR","statementKind":"DOCUMENTED","source":"IMAGE","checkState":"OCR_MISMATCH"},
                {"indicatorId":9101,"page":5,"quote":"문서 바깥 쪽","statementKind":"DOCUMENTED"},
                {"indicatorId":9101,"page":1,"quote":"취소한 후보","statementKind":"DOCUMENTED"}
                """);
        String endpoint = API + "/analyses/" + id + "/candidates/";
        var consultant = user(1001, "CONSULTANT");
        mvc.perform(post(endpoint + "4/dismiss").with(user(1000, "CORP"))).andExpect(status().isNoContent());
        for (int ordinal : List.of(1, 2, 3, 4)) {
            mvc.perform(post(endpoint + ordinal + "/approve").with(consultant)).andExpect(status().isConflict());
        }
        mvc.perform(post(endpoint + "99/approve").with(consultant)).andExpect(status().isNotFound());
        db.update("UPDATE indicator SET site_scoped=false WHERE id=9101");
        mvc.perform(post(endpoint + "0/approve").with(consultant)).andExpect(status().isConflict());
        db.update("UPDATE indicator SET site_scoped=true WHERE id=9101");
        db.update("DELETE FROM org_framework WHERE org_id=100 AND framework_code='TNFD'");
        mvc.perform(post(endpoint + "0/approve").with(consultant)).andExpect(status().isConflict());
        db.update("INSERT INTO org_framework(org_id,framework_code) VALUES(100,'TNFD')");
        db.update("UPDATE rnw_doc_analysis_page SET ai_state='FAILED' WHERE analysis_id=? AND page=1", id);
        mvc.perform(post(endpoint + "0/approve").with(consultant)).andExpect(status().isConflict());
        db.update("UPDATE rnw_doc_analysis_page SET ai_state='DONE' WHERE analysis_id=? AND page=1", id);
        mvc.perform(put(API + "/evidence/indicators/9101").param("siteId", "1").with(user(1000, "CORP"))
                .contentType("application/json").content("{\"valueText\":\"기업 직접 입력\"}")).andExpect(status().isOk());
        mvc.perform(post(endpoint + "0/approve").with(consultant)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVIDENCE_ALREADY_EXISTS"));
        assertThat(db.queryForObject("SELECT value_text FROM evidence WHERE org_id=100 AND site_id=1 AND indicator_id=9101 AND origin_key='manual'", String.class))
                .isEqualTo("기업 직접 입력");
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_evidence_source", Integer.class)).isZero();
        assertThat(repo.candidates(id)).allMatch(c -> c.approvedAt() == null);
        db.update("UPDATE customer_project SET created_by=1002 WHERE id=10");
        mvc.perform(post(endpoint + "0/approve").with(consultant)).andExpect(status().isNotFound());
        mvc.perform(post(endpoint + "0/approve").with(user(1002, "CONSULTANT"))).andExpect(status().isNotFound());
    }

    @Test void numericApprovalStoresExactSingleActualValueAndRejectsRangeAndTarget() throws Exception {
        assignments();
        db.update("UPDATE indicator SET input_type='number' WHERE id=9101");
        var d = document(100, 1, "DOCUMENT", "approval-number");
        long id = approvalRun(d, """
                {"indicatorId":9101,"page":1,"quote":"실측 1,234.5678 ha","statementKind":"DOCUMENTED",
                  "measurements":[{"kind":"ACTUAL","value":"1,234.5678","unit":"ha"}]},
                {"indicatorId":9101,"page":1,"quote":"목표 10 ha","statementKind":"DOCUMENTED",
                  "measurements":[{"kind":"TARGET","value":"10","unit":"ha"}]},
                {"indicatorId":9101,"page":1,"quote":"실측 10에서 20 ha","statementKind":"DOCUMENTED",
                  "measurements":[{"kind":"ACTUAL","value":"10","unit":"ha"}],"ranges":[{"lowerBound":"10","upperBound":"20"}]}
                """);
        String endpoint = API + "/analyses/" + id + "/candidates/";
        var consultant = user(1001, "CONSULTANT");
        for (int ordinal : List.of(1, 2)) {
            mvc.perform(post(endpoint + ordinal + "/approve").with(consultant)).andExpect(status().isConflict());
        }
        mvc.perform(post(endpoint + "0/approve").with(consultant)).andExpect(status().isNoContent());
        assertThat(db.queryForObject("SELECT value_num FROM evidence WHERE org_id=100 AND site_id=1 AND indicator_id=9101",
                java.math.BigDecimal.class)).isEqualByComparingTo("1234.5678");
        assertThat(db.queryForObject("SELECT unit FROM evidence WHERE org_id=100 AND site_id=1 AND indicator_id=9101",
                String.class)).isEqualTo("ha");
    }

    @Test void numericApprovalRequiresTheOcrUnitToMatchBeforeWritingEvidence() throws Exception {
        assignments();
        db.update("UPDATE indicator SET input_type='number' WHERE id=9101");
        var d = document(100, 1, "DOCUMENT", "approval-ocr-unit");
        long id = approvalRun(d, """
                {"indicatorId":9101,"page":1,"quote":"2025년 복원 면적 실측값 12 ha","statementKind":"DOCUMENTED",
                 "source":"IMAGE","checkState":"IMAGE_ONLY","measurements":[{"kind":"ACTUAL","value":"12","unit":"ha"}]},
                {"indicatorId":9101,"page":1,"quote":"2025년 복원 면적 실측값 12 m²","statementKind":"DOCUMENTED",
                 "source":"IMAGE","checkState":"IMAGE_ONLY","measurements":[{"kind":"ACTUAL","value":"12","unit":"m²"}]}
                """);
        repo.enqueueOcr(id, 1);
        var job = repo.claimOcr(UUID.randomUUID(), 600).orElseThrow();
        when(screening.ocrCheck(anyMap())).thenReturn(json.readTree("""
                {"results":[{"ordinal":0,"checkState":"OCR_NUMBERS","regions":[[0.1,0.1,0.9,0.2]]},
                  {"ordinal":1,"checkState":"OCR_MATCHED","quote":"2025년 복원 면적 실측값 12 m²",
                    "measurements":[{"kind":"ACTUAL","value":"12","unit":"m²"}],"ranges":[],"statementKind":"DOCUMENTED"}]}
                """));
        ocr.complete(job.id(), new DocOcrService.Result(job.lease().toString(), true,
                json.readTree("""
                        [{"text":"2025년 복원 면적 실측값 12 m²","region":[0.1,0.1,0.9,0.2]}]
                        """), null, 2));
        String endpoint = API + "/analyses/" + id + "/candidates/";
        var consultant = user(1001, "CONSULTANT");
        mvc.perform(post(endpoint + "0/approve").with(consultant)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANDIDATE_APPROVAL_BLOCKED"));
        assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE org_id=100 AND indicator_id=9101", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_evidence_source", Integer.class)).isZero();
        assertThat(repo.candidates(id).get(0).approvedAt()).isNull();

        mvc.perform(post(endpoint + "1/approve").with(consultant)).andExpect(status().isNoContent());
        assertThat(db.queryForMap("SELECT value_num, unit FROM evidence WHERE org_id=100 AND site_id=1 AND indicator_id=9101"))
                .containsEntry("value_num", new java.math.BigDecimal("12.0000")).containsEntry("unit", "m²");
    }

    private long approvalRun(Document d, String candidates) throws Exception {
        share(d, 10L).andExpect(status().isOk());
        request(d, d.file(), 1001, "CONSULTANT").andExpect(status().isAccepted());
        String name = db.queryForObject("SELECT title FROM rnw_material WHERE id=?", String.class, d.material());
        inspection(name);
        when(screening.unit(anyMap())).thenReturn(json.readTree("{\"status\":\"DONE\",\"candidates\":[" + candidates + "]}"));
        var worker = withoutOcr();
        worker.tick(); worker.tick(); worker.tick();
        return db.queryForObject("SELECT id FROM rnw_doc_analysis WHERE material_id=?", Long.class, d.material());
    }

    @Test void meaningChangesRejectOldCandidatesWithoutWritingEvidenceOrApprovalHistory() throws Exception {
        assignments();
        db.update("""
                UPDATE indicator SET name='사업장 취수량',required_data='보고연도 취수량(m³)',
                  summary='사업장에서 취수한 물의 양',disclosure_name='취수량 공시',input_type='number' WHERE id=9101
                """);
        var d = document(100, 1, "DOCUMENT", "approval-definition-drift");
        long id = approvalRun(d, """
                {"indicatorId":9101,"page":1,"quote":"2025년 사업장 취수량은 12 m³입니다.","statementKind":"DOCUMENTED",
                  "measurements":[{"kind":"ACTUAL","value":"12","unit":"m³"}]}
                """);
        for (String field : List.of("name", "required_data", "summary", "disclosure_name")) {
            db.update("""
                    UPDATE indicator SET name='사업장 취수량',required_data='보고연도 취수량(m³)',
                      summary='사업장에서 취수한 물의 양',disclosure_name='취수량 공시' WHERE id=9101
                    """);
            db.update("UPDATE indicator SET " + field + "=? WHERE id=9101", "폐수 배출량으로 바뀐 정의");
            mvc.perform(post(API + "/analyses/" + id + "/candidates/0/approve").with(user(1001, "CONSULTANT")))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANDIDATE_APPROVAL_BLOCKED"));
            assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE org_id=100 AND indicator_id=9101", Integer.class))
                    .as(field + " 변경은 이전 후보를 저장하지 않는다").isZero();
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_evidence_source", Integer.class)).isZero();
            assertThat(repo.candidates(id).get(0).approvedAt()).isNull();
        }
    }

    @Test void definitionChangesDoNotRewriteAnAlreadyApprovedCandidateOrItsEvidence() throws Exception {
        assignments();
        var d = document(100, 1, "DOCUMENT", "approval-history-definition-drift");
        long id = approvalRun(d, """
                {"indicatorId":9101,"page":1,"quote":"원문 대조를 마친 과거 근거","statementKind":"DOCUMENTED"}
                """);
        String endpoint = API + "/analyses/" + id + "/candidates/0/approve";
        mvc.perform(post(endpoint).with(user(1001, "CONSULTANT"))).andExpect(status().isNoContent());
        var evidence = db.queryForMap("SELECT * FROM evidence WHERE org_id=100 AND site_id=1 AND indicator_id=9101");
        var source = db.queryForMap("SELECT * FROM rnw_evidence_source WHERE org_id=100 AND indicator_id=9101");
        var approved = repo.candidates(id).get(0);
        db.update("UPDATE indicator SET name='변경된 항목',required_data='새 요구자료',summary='새 요약' WHERE id=9101");
        mvc.perform(post(endpoint).with(user(1001, "CONSULTANT"))).andExpect(status().isNoContent());
        assertThat(db.queryForMap("SELECT * FROM evidence WHERE org_id=100 AND site_id=1 AND indicator_id=9101")).isEqualTo(evidence);
        assertThat(db.queryForMap("SELECT * FROM rnw_evidence_source WHERE org_id=100 AND indicator_id=9101")).isEqualTo(source);
        assertThat(repo.candidates(id).get(0)).isEqualTo(approved);
    }

    @Test void definitionUpdateThatWinsTheLockMakesTheWaitingApprovalConflict() throws Exception {
        assignments();
        var d = document(100, 1, "DOCUMENT", "definition-update-first");
        long id = approvalRun(d, """
                {"indicatorId":9101,"page":1,"quote":"예전 정의로 대조한 근거","statementKind":"DOCUMENTED"}
                """);
        var updated = new CountDownLatch(1);
        var commitUpdate = new CountDownLatch(1);
        var approvalStarted = new CountDownLatch(1);
        var approvalPid = new AtomicInteger();
        doAnswer(call -> {
            approvalPid.set(db.queryForObject("SELECT pg_backend_pid()", Integer.class));
            approvalStarted.countDown();
            return call.callRealMethod();
        }).when(approvalDefinitionSpy()).lockActiveApprovalDefinition(9101);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var update = pool.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                db.update("UPDATE indicator SET required_data='변경된 의미' WHERE id=9101");
                updated.countDown();
                await(commitUpdate);
                return 1;
            }));
            assertThat(updated.await(10, TimeUnit.SECONDS)).isTrue();
            var approval = pool.submit(() -> mvc.perform(post(API + "/analyses/" + id + "/candidates/0/approve")
                    .with(user(1001, "CONSULTANT"))).andReturn().getResponse().getStatus());
            assertThat(approvalStarted.await(10, TimeUnit.SECONDS)).isTrue();
            awaitDatabaseLock(approvalPid.get());
            commitUpdate.countDown();
            assertThat(update.get(10, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(approval.get(10, TimeUnit.SECONDS)).isEqualTo(409);
            assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE org_id=100 AND indicator_id=9101", Integer.class)).isZero();
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_evidence_source", Integer.class)).isZero();
            assertThat(repo.candidates(id).get(0).approvedAt()).isNull();
        } finally {
            commitUpdate.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test void approvalKeepsTheDefinitionLockUntilItsEvidenceAndHistoryCommit() throws Exception {
        assignments();
        var d = document(100, 1, "DOCUMENT", "definition-approval-first");
        long id = approvalRun(d, """
                {"indicatorId":9101,"page":1,"quote":"정의 변경 전에 승인한 근거","statementKind":"DOCUMENTED"}
                """);
        var definitionLocked = new CountDownLatch(1);
        var finishApproval = new CountDownLatch(1);
        var updateStarted = new CountDownLatch(1);
        var updatePid = new AtomicInteger();
        doAnswer(call -> {
            Object definition = call.callRealMethod();
            // 정의를 읽은 JPA와 근거를 쓰는 JDBC가 같은 트랜잭션 연결을 사용해야 잠금이 저장까지 유효하다.
            assertThat(((Number) entityManager.createNativeQuery("SELECT pg_backend_pid()").getSingleResult()).intValue())
                    .isEqualTo(db.queryForObject("SELECT pg_backend_pid()", Integer.class));
            definitionLocked.countDown();
            await(finishApproval);
            return definition;
        }).when(approvalDefinitionSpy()).lockActiveApprovalDefinition(9101);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var approval = pool.submit(() -> mvc.perform(post(API + "/analyses/" + id + "/candidates/0/approve")
                    .with(user(1001, "CONSULTANT"))).andReturn().getResponse().getStatus());
            assertThat(definitionLocked.await(10, TimeUnit.SECONDS)).isTrue();
            var update = pool.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                updatePid.set(db.queryForObject("SELECT pg_backend_pid()", Integer.class));
                updateStarted.countDown();
                return db.update("UPDATE indicator SET required_data='승인 뒤 적용할 새 정의' WHERE id=9101");
            }));
            assertThat(updateStarted.await(10, TimeUnit.SECONDS)).isTrue();
            awaitDatabaseLock(updatePid.get());
            assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE org_id=100 AND indicator_id=9101", Integer.class)).isZero();
            finishApproval.countDown();
            assertThat(approval.get(10, TimeUnit.SECONDS)).isEqualTo(204);
            assertThat(update.get(10, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(db.queryForObject("SELECT value_text FROM evidence WHERE org_id=100 AND indicator_id=9101", String.class))
                    .isEqualTo("정의 변경 전에 승인한 근거");
            assertThat(repo.candidates(id).get(0).approvedAt()).isNotNull();
            assertThat(db.queryForObject("SELECT required_data FROM indicator WHERE id=9101", String.class)).isEqualTo("승인 뒤 적용할 새 정의");
        } finally {
            finishApproval.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    /** 준비 중에는 트랜잭션 프록시를 호출하지 않고, 실제 승인 트랜잭션 안에서 실행될 spy만 설정한다. */
    private IndicatorInputService approvalDefinitionSpy() {
        return AopTestUtils.getUltimateTargetObject(approvalDefinitions);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("검증 동작을 기다리다 시간이 지났습니다");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    /** 대기 시간을 추측하지 않고 실제 다른 DB 연결의 행 잠금 대기를 확인한다. */
    private void awaitDatabaseLock(int pid) {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < until) {
            if (Boolean.TRUE.equals(db.queryForObject("SELECT wait_event_type='Lock' FROM pg_stat_activity WHERE pid=?", Boolean.class, pid))) return;
            java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        fail("DB 연결 %s가 정의 행 잠금을 기다리지 않았습니다", pid);
    }

    @Test void revokingWhileRenderingOrCheckingOcrDoesNotExposeThePageOrReplaceExistingEvidence() throws Exception {
        assignments();
        var d = document(100, 1, "DOCUMENT", "late-review");
        share(d, 10L).andExpect(status().isOk());
        request(d, d.file(), 1001, "CONSULTANT").andExpect(status().isAccepted());
        long id = db.queryForObject("SELECT id FROM rnw_doc_analysis WHERE material_id=?", Long.class, d.material());
        inspection("late-review");
        when(screening.unit(anyMap())).thenReturn(json.readTree("""
                {"status":"DONE","candidates":[{"indicatorId":9101,"page":1,"source":"IMAGE","quote":"previous evidence"}]}
                """));
        var worker = withoutOcr();
        worker.tick(); worker.tick(); worker.tick();
        repo.enqueueOcr(id, 1);
        var job = repo.claimOcr(UUID.randomUUID(), 600).orElseThrow();
        when(screening.ocrCheck(anyMap())).thenAnswer(call -> {
            share(d, null).andExpect(status().isOk());
            return json.readTree("""
                    {"results":[{"ordinal":0,"checkState":"OCR_MATCHED","quote":"late replacement"}]}
                    """);
        });
        ocr.complete(job.id(), new DocOcrService.Result(job.lease().toString(), true, json.createArrayNode(), null, 2));
        var candidate = repo.candidates(id).get(0);
        assertThat(candidate.quote()).isEqualTo("previous evidence");
        assertThat(candidate.checkState()).isEqualTo("OCR_FAILED");
        share(d, 10L).andExpect(status().isOk());
        when(screening.render(eq("late-review.pdf"), anyString(), eq(1), eq(1600))).thenAnswer(call -> {
            share(d, null).andExpect(status().isOk());
            return new byte[]{1, 2, 3};
        });
        mvc.perform(get(API + "/analyses/" + id + "/pages/1").with(user(1001, "CONSULTANT")))
                .andExpect(status().isNotFound());
    }

    @Test void failingOldInspectionYieldsToNewDocumentAndQueuedOcrReconciliation() {
        long a = run("timeout"), b = run("healthy"), c = run("ocr");
        db.update("UPDATE rnw_doc_analysis SET created_at=now()-interval '2 minutes' WHERE id=?", a);
        db.update("UPDATE rnw_doc_analysis SET created_at=now()-interval '1 minute' WHERE id=?", b);
        db.update("UPDATE rnw_doc_analysis SET status='SUCCEEDED',phase='DONE',page_count=1 WHERE id=?", c);
        db.update("INSERT INTO rnw_doc_analysis_page(analysis_id,page,kind,images,ai_state) VALUES(?,1,'SCAN',1,'DONE')", c);
        db.update("INSERT INTO rnw_doc_analysis_unit(analysis_id,seq,first_page,last_page,status) VALUES(?,0,1,1,'DONE')", c);
        db.update("INSERT INTO rnw_doc_analysis_candidate(analysis_id,ordinal,unit_seq,indicator_id,page,quote,statement_kind,source,check_state) VALUES(?,0,0,9101,1,'synthetic image quote','DOCUMENTED','IMAGE','IMAGE_ONLY')", c);
        repo.enqueueOcr(c, 1);
        timeout("timeout"); inspection("healthy");
        when(screening.unit(anyMap())).thenReturn(json.readTree("{\"status\":\"NO_EVIDENCE\",\"candidates\":[]}"));
        when(screening.ocr(anyString(), anyString(), eq(1))).thenReturn(json.readTree("{\"blocks\":[]}"));
        when(screening.ocrCheck(anyMap())).thenReturn(json.readTree("{\"results\":[{\"ordinal\":0,\"checkState\":\"OCR_MATCHED\",\"quote\":\"synthetic image quote\"}]}"));
        var worker = worker();
        worker.tick();
        assertThat(failures(a)).isEqualTo(1);
        assertThat(repo.run(a).orElseThrow().attempts()).isEqualTo(1);
        assertThat(repo.candidates(c).get(0).checkState()).isEqualTo("OCR_MATCHED");
        assertThat(db.queryForObject("SELECT status FROM rnw_doc_ocr_job WHERE analysis_id=?", String.class, c)).isEqualTo("DONE");
        worker.tick(); worker.tick(); worker.tick();
        assertThat(repo.run(b).orElseThrow().status()).isEqualTo("NO_EVIDENCE");
        assertThat(repo.run(a).orElseThrow().status()).isEqualTo("RUNNING");
        verify(screening, times(1)).inspect("timeout.pdf", "a".repeat(64));
        verify(screening, times(1)).ocrCheck(anyMap());
    }

    @Test void automaticFailuresHaveBackoffAndCapWhileExplicitRetryStartsANewBudget() {
        long a = run("timeout"); timeout("timeout"); var worker = withoutOcr();
        for (int n = 1; n <= 3; n++) {
            if (n > 1) due(a);
            worker.tick();
            assertThat(failures(a)).isEqualTo(n);
            assertThat(repo.run(a).orElseThrow().attempts()).isEqualTo(1);
            if (n < 3) {
                double delay = db.queryForObject("SELECT extract(epoch FROM(next_retry_at-now())) FROM rnw_doc_analysis WHERE id=?", Double.class, a);
                assertThat(delay).isBetween(n == 1 ? 27.0 : 57.0, n == 1 ? 31.0 : 61.0);
                assertThat(repo.claim(UUID.randomUUID(), 900)).isEmpty();
            }
        }
        assertThat(repo.run(a).orElseThrow().status()).isEqualTo("FAILED");
        assertThat(repo.run(a).orElseThrow().phase()).isEqualTo("DONE");
        assertThat(repo.run(a).orElseThrow().errorCode()).isEqualTo("ANALYSIS_TIMEOUT");
        assertThat(db.queryForObject("SELECT next_retry_at IS NULL AND finished_at IS NOT NULL FROM rnw_doc_analysis WHERE id=?", Boolean.class, a)).isTrue();
        worker.tick(); verify(screening, times(3)).inspect("timeout.pdf", "a".repeat(64));
        service.retry(CORP, a);
        assertThat(repo.run(a).orElseThrow().attempts()).isEqualTo(2);
        assertThat(failures(a)).isZero();
        worker.tick(); assertThat(failures(a)).isEqualTo(1);
        assertThat(repo.run(a).orElseThrow().status()).isEqualTo("RUNNING");
    }

    @Test void successfulCheckpointClearsConsecutiveFailureBudget() {
        long a = run("recovering"); timeout("recovering"); var worker = withoutOcr();
        worker.tick(); assertThat(failures(a)).isEqualTo(1);
        due(a); inspection("recovering"); worker.tick();
        assertThat(failures(a)).isZero();
        assertThat(repo.run(a).orElseThrow().phase()).isEqualTo("AI");
        assertThat(repo.run(a).orElseThrow().errorCode()).isNull();
        assertThat(db.queryForObject("SELECT next_retry_at IS NULL FROM rnw_doc_analysis WHERE id=?", Boolean.class, a)).isTrue();
        when(screening.unit(anyMap())).thenThrow(new IllegalStateException("synthetic worker error"));
        worker.tick(); assertThat(failures(a)).isEqualTo(1);
        assertThat(repo.run(a).orElseThrow().errorCode()).isEqualTo("WORKER_ERROR");
    }

    @Test void explicitRetryPreservesFinishedUnitsCandidateOrdinalsAndExistingEvidence() {
        long a = run("preserved"); UUID lease = UUID.randomUUID(); assertThat(repo.claim(lease, 900)).contains(a);
        assertThat(repo.saveInspection(a, lease, 2, 2, 0,
                List.of(new DocAnalysisRepository.Page(1,"TEXT",100,0,"WAIT","NONE",null), new DocAnalysisRepository.Page(2,"TEXT",100,0,"WAIT","NONE",null)),
                List.of(new int[]{0,1,1}, new int[]{1,2,2}))).isTrue();
        assertThat(repo.saveUnit(a, lease, 0, "DONE", null, "{}", 1,
                List.of(new DocAnalysisRepository.NewCandidate(9101,1,"preserved quote",null,null,"DOCUMENTED",null,null,"[]","[]","TEXT","TEXT_MATCHED","[]","[]")),
                2,10,5,"DONE",null)).isTrue();
        repo.dismiss(a, 0, 1000L);
        db.update("INSERT INTO evidence(org_id,site_id,indicator_id,value_text,source_kind,verification,class,origin_key) VALUES(100,1,9101,'approved existing evidence','MANUAL','VERIFIED','CORP_INPUT','retry-preservation')");
        repo.release(a, lease);
        when(screening.unit(anyMap())).thenThrow(new IllegalStateException("synthetic downstream error"));
        var worker = withoutOcr();
        for (int i = 0; i < 3; i++) { if (i > 0) due(a); worker.tick(); }
        assertThat(repo.run(a).orElseThrow().status()).isEqualTo("FAILED");
        service.retry(CORP, a);
        assertThat(repo.units(a).get(0).status()).isEqualTo("DONE");
        assertThat(repo.units(a).get(0).attempts()).isEqualTo(1);
        assertThat(repo.candidates(a)).hasSize(1);
        assertThat(repo.candidates(a).get(0).ordinal()).isZero();
        assertThat(repo.candidates(a).get(0).dismissedAt()).isNotNull();
        assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE origin_key='retry-preservation' AND verification='VERIFIED'", Integer.class)).isEqualTo(1);
        doReturn(json.readTree("{\"status\":\"NO_EVIDENCE\",\"candidates\":[]}")).when(screening).unit(anyMap());
        worker.tick(); worker.tick();
        assertThat(repo.run(a).orElseThrow().status()).isEqualTo("SUCCEEDED");
        assertThat(repo.units(a).get(0).attempts()).isEqualTo(1);
        assertThat(repo.units(a).get(1).attempts()).isEqualTo(1);
        assertThat(repo.candidates(a)).hasSize(1);
    }

    @Test void expiredOrReplacedLeaseCannotWriteFailureBackoffOrCompletion() {
        long a = run("lease"); UUID old = UUID.randomUUID(); assertThat(repo.claim(old, 900)).contains(a);
        db.update("UPDATE rnw_doc_analysis SET lease_until=now()-interval '1 second' WHERE id=?", a);
        assertThat(repo.deferFailure(a, old, "ANALYSIS_TIMEOUT")).isZero();
        assertThat(repo.fail(a, old, "INVALID_FILE", "INVALID_PDF")).isZero();
        repo.finish(a, old, "FAILED", "late"); repo.release(a, old);
        assertThat(failures(a)).isZero();
        UUID current = UUID.randomUUID(); assertThat(repo.claim(current, 900)).contains(a);
        assertThat(repo.deferFailure(a, old, "ANALYSIS_TIMEOUT")).isZero();
        assertThat(repo.saveInspection(a, old, 1, 1, 0, List.of(), List.of())).isFalse();
        assertThat(repo.saveUnit(a, old, 0, "DONE", null, "{}", 1, List.of(), 0,0,0,"DONE",null)).isFalse();
        repo.finish(a, old, "FAILED", "late"); repo.release(a, old);
        assertThat(repo.run(a).orElseThrow().status()).isEqualTo("RUNNING");
        assertThat(db.queryForObject("SELECT lease_token FROM rnw_doc_analysis WHERE id=?", UUID.class, a)).isEqualTo(current);
        assertThat(repo.deferFailure(a, current, "ANALYSIS_TIMEOUT")).isEqualTo(1);
        var scheduled = db.queryForObject("SELECT next_retry_at FROM rnw_doc_analysis WHERE id=?", java.sql.Timestamp.class, a);
        repo.release(a, old); repo.fail(a, old, "INVALID_FILE", "INVALID_PDF");
        assertThat(db.queryForObject("SELECT next_retry_at FROM rnw_doc_analysis WHERE id=?", java.sql.Timestamp.class, a)).isEqualTo(scheduled);
        assertThat(failures(a)).isEqualTo(1);
    }

    @Test void permanentInspectionErrorEndsImmediatelyAndNextDocumentCanProceed() {
        long a = run("invalid"), b = run("healthy");
        db.update("UPDATE rnw_doc_analysis SET created_at=now()-interval '1 minute' WHERE id=?", a);
        when(screening.inspect(eq("invalid.pdf"), anyString())).thenThrow(new DocScreeningClient.ScreeningFailure(400,"INVALID_PDF"));
        inspection("healthy"); var worker = withoutOcr(); worker.tick();
        assertThat(repo.run(a).orElseThrow().status()).isEqualTo("INVALID_FILE");
        assertThat(failures(a)).isZero();
        assertThatThrownBy(() -> service.retry(CORP,a)).isInstanceOf(RuntimeException.class);
        worker.tick(); assertThat(repo.run(b).orElseThrow().phase()).isEqualTo("AI");
        verify(screening,times(1)).inspect("invalid.pdf","a".repeat(64));
    }
}
