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
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.renewal.RenewalProperties;
import kr.terre.renewal.common.ApiException;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

/** 재공유·명시 요청·OCR 임대의 실제 저장 경로. 독립 스키마와 합성 메타데이터만 사용한다. */
@Tag("integration") @SpringBootTest @AutoConfigureMockMvc @DirtiesContext @TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(30)
class DocOcrResumeIntegrationTest {
    static final String SCHEMA = "renewal_ocr_resume_" + UUID.randomUUID().toString().replace("-", "");
    static final String API = "/api/v1/renewal";
    @Autowired JdbcTemplate db;
    @Autowired DocAnalysisRepository repo;
    @Autowired DocOcrService ocr;
    @Autowired RenewalProperties properties;
    @Autowired ObjectMapper json;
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
        p.add("spring.datasource.hikari.connection-init-sql", () -> "SET lock_timeout = '5s'");
        p.add("terre.company-dir", () -> Path.of("build", SCHEMA, "empty-company").toAbsolutePath().toString());
        p.add("terre.company-mapping-file", () -> ""); p.add("terre.admin-password", () -> "");
        p.add("terre.upload-dir", () -> Path.of("build", SCHEMA, "uploads").toAbsolutePath().toString());
        p.add("terre.storage.kind", () -> "local"); p.add("DOC_ANALYSIS_ENABLED", () -> true);
        p.add("OCR_WORKER_TOKEN", () -> "");
    }

    @BeforeEach void fixtures() {
        assertThat(db.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member,industry,indicator CASCADE");
        db.update("INSERT INTO organization(id,name,contract_status,plan) VALUES(100,'OCR 재개 검증 기업','ACTIVE','PRO')");
        db.update("""
                INSERT INTO member(id,email,password_hash,name,role,status,org_id) VALUES
                (1000,'ocr-owner@example.invalid','unused','기업 담당자','CORP','ACTIVE',100),
                (1001,'ocr-consultant@example.invalid','unused','담당 컨설턴트','CONSULTANT','ACTIVE',NULL),
                (1002,'ocr-other@example.invalid','unused','다른 컨설턴트','CONSULTANT','ACTIVE',NULL)
                """);
        db.update("""
                INSERT INTO admin_region(code,name,full_name,level,geom,source)
                VALUES('1101000100','합성 지역','합성 지역','EMD',
                  ST_GeomFromText('MULTIPOLYGON(((127 35,128 35,128 36,127 36,127 35)))',4326),'test')
                ON CONFLICT DO NOTHING
                """);
        db.update("INSERT INTO site(id,org_id,name,geom,region_code) VALUES(1,100,'합성 사업장',ST_SetSRID(ST_MakePoint(127,35),4326),'1101000100')");
        db.update("INSERT INTO customer_project(id,org_id,region_code,start_month,created_by) VALUES(10,100,'1101000100','2026-11',1001)");
        db.update("INSERT INTO indicator(id,framework_code,code,name,evidence_rule,sort,active,site_scoped,input_type) VALUES(9101,'TNFD','TEST-OCR-RESUME','자료 입력','corp',990,true,true,'text')");
        db.update("INSERT INTO org_framework(org_id,framework_code) VALUES(100,'TNFD') ON CONFLICT DO NOTHING");
        db.update("INSERT INTO app_setting(key,value) VALUES('plan.paywall_enabled','false') ON CONFLICT(key) DO UPDATE SET value='false'");
        reset(screening);
        when(screening.relative(anyString())).thenAnswer(i -> i.getArgument(0));
        when(screening.ocrCheck(anyMap())).thenReturn(json.readTree("""
                {"results":[{"ordinal":0,"checkState":"OCR_MATCHED","quote":"재대조한 합성 원문"}]}
                """));
    }

    @AfterAll void cleanup() { db.execute("DROP SCHEMA " + SCHEMA + " CASCADE"); }
    record Document(long material, long revision, long file, long run) {}
    RequestPostProcessor user(long id, String role) {
        return jwt().jwt(j -> j.subject(Long.toString(id)))
                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_" + role));
    }
    ResultActions share(Document d, Long project) throws Exception {
        return mvc.perform(put(API + "/site-materials/" + d.material() + "/consultant-share").with(user(1000,"CORP"))
                .contentType("application/json").content("{\"revisionId\":" + d.revision() + ",\"projectId\":" + project + "}"));
    }
    ResultActions request(Document d) throws Exception {
        return mvc.perform(post(API + "/materials/" + d.material() + "/analyses").with(user(1001,"CONSULTANT"))
                .contentType("application/json").content("{\"framework\":\"TNFD\",\"fileId\":" + d.file() + "}"));
    }
    Document document() throws Exception {
        long material = db.queryForObject("INSERT INTO rnw_material(org_id,site_id,kind,created_by,title) VALUES(100,1,'DOCUMENT',1000,'합성 OCR 문서') RETURNING id", Long.class);
        long revision = db.queryForObject("INSERT INTO rnw_material_revision(material_id,revision_no,status,created_by) VALUES(?,1,'REGISTERED',1000) RETURNING id", Long.class, material);
        long file = db.queryForObject("INSERT INTO rnw_material_file(revision_id,role,file_name,mime,size_bytes,sha256,storage_path) VALUES(?,'ORIGINAL','synthetic-resume.pdf','application/pdf',1,?,'synthetic-resume.pdf') RETURNING id", Long.class, revision, "a".repeat(64));
        db.update("UPDATE rnw_material SET current_revision_id=? WHERE id=?", revision, material);
        var d = new Document(material, revision, file, 0);
        share(d,10L).andExpect(status().isOk()); request(d).andExpect(status().isAccepted());
        long id = db.queryForObject("SELECT id FROM rnw_doc_analysis WHERE material_id=?", Long.class, material);
        db.update("UPDATE rnw_doc_analysis SET status='SUCCEEDED',phase='DONE',page_count=1,finished_at=now() WHERE id=?", id);
        db.update("INSERT INTO rnw_doc_analysis_unit(analysis_id,seq,first_page,last_page,status) VALUES(?,0,1,1,'DONE')", id);
        page(id,1,"QUEUED"); candidate(id,0,1,"IMAGE","IMAGE_ONLY");
        return new Document(material,revision,file,id);
    }
    void page(long id, int page, String state) {
        db.update("INSERT INTO rnw_doc_analysis_page(analysis_id,page,kind,images,ai_state,ocr_state) VALUES(?,?,'SCAN',1,'DONE',?)", id,page,state);
    }
    void candidate(long id, int ordinal, int page, String source, String state) {
        db.update("INSERT INTO rnw_doc_analysis_candidate(analysis_id,ordinal,unit_seq,indicator_id,page,quote,statement_kind,source,check_state) VALUES(?,?,0,9101,?,'보존할 합성 원문','DOCUMENTED',?,?)", id,ordinal,page,source,state);
    }
    Map<String,Object> job(long job) { return db.queryForMap("SELECT * FROM rnw_doc_ocr_job WHERE id=?",job); }
    Map<String,Object> candidate(long id,int ordinal) { return db.queryForMap("SELECT * FROM rnw_doc_analysis_candidate WHERE analysis_id=? AND ordinal=?",id,ordinal); }
    long failedJob(long id,int page,String error) {
        return db.queryForObject("""
                INSERT INTO rnw_doc_ocr_job(analysis_id,page,status,attempts,lease_token,lease_until,error_code,ms,finished_at)
                VALUES(?,?,'FAILED',3,?,now(),?,5,now()) RETURNING id
                """,Long.class,id,page,UUID.randomUUID(),error);
    }
    void complete(DocAnalysisRepository.OcrJob j) {
        ocr.complete(j.id(),new DocOcrService.Result(j.lease().toString(),true,json.createArrayNode(),null,2));
    }

    @Test void explicitSameRequestResumesRevokedOcrAndRejectsOldLease() throws Exception {
        var d=document(); repo.enqueueOcr(d.run(),1);
        var old=repo.claimOcr(UUID.randomUUID(),600).orElseThrow();
        var before=repo.run(d.run()).orElseThrow();
        share(d,null).andExpect(status().isOk());
        var storage=mock(AttachmentStore.class);
        var source=new DocOcrService(repo,screening,properties,json,storage);
        assertThatThrownBy(()->source.source(source.sourceRef(old.id(),old.lease().toString()))).isInstanceOfSatisfying(ApiException.class,
                e->assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verifyNoInteractions(storage);
        assertThatThrownBy(()->complete(old)).isInstanceOf(ApiException.class);
        assertThat(job(old.id())).containsEntry("status","FAILED").containsEntry("error_code","DOCUMENT_ACCESS_REVOKED");
        request(d).andExpect(status().isNotFound());
        assertThat(repo.ocrBlocks(d.run(),1)).isEmpty();
        share(d,10L).andExpect(status().isOk());
        assertThat(repo.claimOcr(UUID.randomUUID(),600)).isEmpty(); // 재공유만으로 자동 재개하지 않는다.
        request(d).andExpect(status().is2xxSuccessful()).andExpect(jsonPath("$.brief.id").value(d.run()));
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_doc_analysis WHERE material_id=?",Integer.class,d.material())).isEqualTo(1);
        assertThat(job(old.id())).containsEntry("status","QUEUED").containsEntry("attempts",0)
                .containsEntry("lease_token",null).containsEntry("lease_until",null).containsEntry("error_code",null)
                .containsEntry("blocks",null).containsEntry("ms",null).containsEntry("finished_at",null);
        assertThat(repo.candidates(d.run()).get(0).checkState()).isEqualTo("IMAGE_ONLY");
        assertThat(repo.pages(d.run()).get(0).ocrState()).isEqualTo("QUEUED");
        assertThatThrownBy(()->complete(old)).isInstanceOf(ApiException.class);
        var current=repo.claimOcr(UUID.randomUUID(),600).orElseThrow();
        assertThat(current.id()).isEqualTo(old.id()); assertThat(current.lease()).isNotEqualTo(old.lease());
        var running=job(current.id());
        assertThatThrownBy(()->complete(old)).isInstanceOf(ApiException.class);
        assertThat(job(current.id())).isEqualTo(running);
        complete(current);
        assertThat(job(current.id())).containsEntry("status","DONE");
        assertThat(repo.candidates(d.run()).get(0).checkState()).isEqualTo("OCR_MATCHED");
        assertThat(repo.run(d.run()).orElseThrow()).isEqualTo(before);
    }

    @Test void accessRevokedBeforeReconciliationCanResumeCompletedOcr() throws Exception {
        assertRecoveryAfterReconciliationRevocation(false);
    }

    @Test void accessRevokedWhileCheckingCanResumeCompletedOcr() throws Exception {
        assertRecoveryAfterReconciliationRevocation(true);
    }

    private void assertRecoveryAfterReconciliationRevocation(boolean whileChecking) throws Exception {
        var d=document(); repo.enqueueOcr(d.run(),1);
        candidate(d.run(),1,1,"IMAGE","IMAGE_ONLY"); repo.dismiss(d.run(),1,1000L);
        var dismissed=candidate(d.run(),1);
        var old=repo.claimOcr(UUID.randomUUID(),600).orElseThrow();
        if (whileChecking) {
            when(screening.ocrCheck(anyMap())).thenAnswer(call->{
                share(d,null).andExpect(status().isOk());
                return json.readTree("{\"results\":[{\"ordinal\":0,\"checkState\":\"OCR_MATCHED\",\"quote\":\"늦은 원문\"}]}");
            });
            complete(old);
        } else {
            assertThat(repo.completeOcr(old.id(),old.lease(),true,"[]",null,2)).isPresent();
            share(d,null).andExpect(status().isOk());
            ocr.apply(d.run(),1);
            verify(screening,never()).ocrCheck(anyMap());
        }
        assertThat(repo.run(d.run()).orElseThrow().status()).isEqualTo("SUCCEEDED");
        assertThat(job(old.id())).containsEntry("status","FAILED").containsEntry("error_code","DOCUMENT_ACCESS_REVOKED");
        assertThat(repo.pages(d.run()).get(0).ocrState()).isEqualTo("FAILED");
        assertThat(repo.candidates(d.run()).get(0).checkState()).isEqualTo("OCR_FAILED");
        assertThat(repo.candidates(d.run()).get(0).quote()).isEqualTo("보존할 합성 원문");
        assertThat(candidate(d.run(),1)).isEqualTo(dismissed);
        assertThat(repo.ocrBlocks(d.run(),1)).isEmpty();
        share(d,10L).andExpect(status().isOk());
        assertThat(repo.claimOcr(UUID.randomUUID(),600)).isEmpty();
        request(d).andExpect(status().is2xxSuccessful()).andExpect(jsonPath("$.brief.id").value(d.run()));
        var current=repo.claimOcr(UUID.randomUUID(),600).orElseThrow();
        assertThat(current.id()).isEqualTo(old.id()); assertThat(current.lease()).isNotEqualTo(old.lease());
        assertThatThrownBy(()->complete(old)).isInstanceOf(ApiException.class);
        doReturn(json.readTree("{\"results\":[{\"ordinal\":0,\"checkState\":\"OCR_MATCHED\",\"quote\":\"복구한 원문\"}]}"))
                .when(screening).ocrCheck(anyMap());
        complete(current);
        assertThat(job(current.id())).containsEntry("status","DONE");
        assertThat(repo.candidates(d.run()).get(0).checkState()).isEqualTo("OCR_MATCHED");
        assertThat(candidate(d.run(),1)).isEqualTo(dismissed);
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_doc_analysis WHERE material_id=?",Integer.class,d.material())).isEqualTo(1);
    }

    @Test void staleReconciliationCannotFailRequeuedOrRunningOcr() throws Exception {
        var d=document(); long id=d.run();
        db.update("UPDATE rnw_doc_analysis_candidate SET check_state='OCR_FAILED' WHERE analysis_id=?",id);
        db.update("UPDATE rnw_doc_analysis_page SET ocr_state='FAILED' WHERE analysis_id=?",id);
        long job=failedJob(id,1,"DOCUMENT_ACCESS_REVOKED");
        request(d).andExpect(status().is2xxSuccessful());
        ocr.apply(id,1); // 예전에 고른 staleOcrPage 콜백이 늦게 실행됨.
        assertThat(job(job)).containsEntry("status","QUEUED");
        assertThat(repo.candidates(id).get(0).checkState()).isEqualTo("IMAGE_ONLY");
        var current=repo.claimOcr(UUID.randomUUID(),600).orElseThrow();
        ocr.apply(id,1);
        assertThat(job(job)).containsEntry("status","RUNNING").containsEntry("lease_token",current.lease());
        assertThat(repo.candidates(id).get(0).checkState()).isEqualTo("IMAGE_ONLY");
        complete(current);
        assertThat(repo.candidates(id).get(0).checkState()).isEqualTo("OCR_MATCHED");
    }

    @Test void oldCheckResultCannotOverwriteANewerCompletedOcrGeneration() throws Exception {
        var d=document(); repo.enqueueOcr(d.run(),1);
        var old=repo.claimOcr(UUID.randomUUID(),600).orElseThrow();
        DocAnalysisRepository.OcrJob[] resumed=new DocAnalysisRepository.OcrJob[1];
        when(screening.ocrCheck(anyMap())).thenAnswer(call->{
            share(d,null).andExpect(status().isOk());
            ocr.apply(d.run(),1); // 옛 대조가 대기 중일 때 현재 권한 회수를 기록한다.
            share(d,10L).andExpect(status().isOk());
            request(d).andExpect(status().is2xxSuccessful());
            resumed[0]=repo.claimOcr(UUID.randomUUID(),600).orElseThrow();
            // 새 OCR도 DONE이지만 새 대조는 일시 장애로 IMAGE_ONLY에 남는다. blocks는 둘 다 []이다.
            doThrow(new DocScreeningClient.ScreeningFailure(503,"SYNTHETIC_CHECK_UNAVAILABLE"))
                    .when(screening).ocrCheck(anyMap());
            complete(resumed[0]);
            return json.readTree("{\"results\":[{\"ordinal\":0,\"checkState\":\"OCR_MATCHED\",\"quote\":\"옛 임대의 늦은 원문\"}]}");
        });
        complete(old);
        assertThat(resumed[0]).isNotNull();
        assertThat(job(old.id())).containsEntry("status","DONE").containsEntry("lease_token",resumed[0].lease());
        assertThat(repo.candidates(d.run()).get(0).checkState()).isEqualTo("IMAGE_ONLY");
        assertThat(repo.candidates(d.run()).get(0).quote()).isEqualTo("보존할 합성 원문");
        doReturn(json.readTree("{\"results\":[{\"ordinal\":0,\"checkState\":\"OCR_MATCHED\",\"quote\":\"새 임대에서 확인한 원문\"}]}"))
                .when(screening).ocrCheck(anyMap());
        ocr.apply(d.run(),1);
        assertThat(repo.candidates(d.run()).get(0).checkState()).isEqualTo("OCR_MATCHED");
        assertThat(repo.candidates(d.run()).get(0).quote()).isEqualTo("새 임대에서 확인한 원문");
    }

    @Test void recoveryAndReconciliationPreserveCompletedApprovedDismissedAndPermanentResults() throws Exception {
        var d=document(); long id=d.run();
        db.update("UPDATE rnw_doc_analysis_candidate SET check_state='OCR_FAILED' WHERE analysis_id=? AND ordinal=0",id);
        db.update("UPDATE rnw_doc_analysis_page SET ocr_state='FAILED' WHERE analysis_id=? AND page=1",id);
        long retry=failedJob(id,1,"DOCUMENT_ACCESS_REVOKED");
        candidate(id,1,1,"IMAGE","OCR_MATCHED"); candidate(id,2,1,"IMAGE","OCR_MATCHED");
        db.update("UPDATE rnw_doc_analysis_candidate SET approved_by=1001,approved_at=now() WHERE analysis_id=? AND ordinal=2",id);
        candidate(id,3,1,"IMAGE","OCR_FAILED"); repo.dismiss(id,3,1000L);
        candidate(id,4,1,"TEXT","TEXT_MATCHED");
        page(id,2,"DONE"); candidate(id,5,2,"IMAGE","OCR_MATCHED");
        long done=db.queryForObject("INSERT INTO rnw_doc_ocr_job(analysis_id,page,status,attempts,blocks,finished_at) VALUES(?,2,'DONE',1,'[]',now()) RETURNING id",Long.class,id);
        page(id,3,"FAILED"); candidate(id,6,3,"IMAGE","OCR_FAILED"); long permanent=failedJob(id,3,"OCR_UNAVAILABLE");
        page(id,4,"FAILED"); candidate(id,7,4,"IMAGE","OCR_FAILED");
        db.update("UPDATE rnw_doc_analysis_candidate SET approved_by=1001,approved_at=now() WHERE analysis_id=? AND ordinal=7",id);
        long approvedOnly=failedJob(id,4,"DOCUMENT_ACCESS_REVOKED");
        db.update("UPDATE rnw_doc_analysis SET page_count=4,pages_scan=4 WHERE id=?",id);
        db.update("UPDATE rnw_doc_analysis_unit SET last_page=4 WHERE analysis_id=?",id);
        db.update("INSERT INTO evidence(org_id,site_id,indicator_id,value_text,source_kind,verification,class,origin_key) VALUES(100,1,9101,'기존 승인 근거','MANUAL','VERIFIED','CORP_INPUT','ocr-resume-preserved')");
        var main=repo.run(id).orElseThrow(); var units=repo.units(id);
        var evidence=db.queryForMap("SELECT * FROM evidence WHERE origin_key='ocr-resume-preserved'");
        var untouched=List.of(1,2,3,4,5,6,7).stream().map(n->candidate(id,n)).toList();
        var jobs=List.of(done,permanent,approvedOnly).stream().map(this::job).toList();
        repo.resumeAccessRevokedOcr(id);
        assertThat(repo.run(id).orElseThrow()).isEqualTo(main); assertThat(repo.units(id)).isEqualTo(units);
        assertThat(List.of(done,permanent,approvedOnly).stream().map(this::job).toList()).isEqualTo(jobs);
        assertThat(List.of(1,2,3,4,5,6,7).stream().map(n->candidate(id,n)).toList()).isEqualTo(untouched);
        when(screening.ocrCheck(anyMap())).thenAnswer(call->{
            @SuppressWarnings("unchecked") var input=(Map<String,Object>)call.getArgument(0);
            @SuppressWarnings("unchecked") var pending=(List<Map<String,Object>>)input.get("candidates");
            assertThat(pending).extracting(c->c.get("ordinal")).containsExactly(0);
            return json.readTree("""
                    {"results":[{"ordinal":0,"checkState":"OCR_MATCHED","quote":"재대조한 원문"},
                      {"ordinal":1,"checkState":"OCR_MATCHED","quote":"덮어쓰면 안 됨"},
                      {"ordinal":2,"checkState":"OCR_MATCHED","quote":"승인을 덮어쓰면 안 됨"},
                      {"ordinal":3,"checkState":"OCR_MATCHED","quote":"제외를 덮어쓰면 안 됨"}]}
                    """);
        });
        var current=repo.claimOcr(UUID.randomUUID(),600).orElseThrow(); assertThat(current.id()).isEqualTo(retry);
        complete(current);
        assertThat(repo.candidates(id).get(0).checkState()).isEqualTo("OCR_MATCHED");
        assertThat(List.of(1,2,3,4,5,6,7).stream().map(n->candidate(id,n)).toList()).isEqualTo(untouched);
        assertThat(List.of(done,permanent,approvedOnly).stream().map(this::job).toList()).isEqualTo(jobs);
        assertThat(db.queryForMap("SELECT * FROM evidence WHERE origin_key='ocr-resume-preserved'")).isEqualTo(evidence);
    }

    @Test void repeatedRequestsDoNotResetQueuedOrRunningWork() throws Exception {
        var d=document(); long id=d.run();
        db.update("UPDATE rnw_doc_analysis_candidate SET check_state='OCR_FAILED' WHERE analysis_id=?",id);
        db.update("UPDATE rnw_doc_analysis_page SET ocr_state='FAILED' WHERE analysis_id=?",id);
        long job=failedJob(id,1,"DOCUMENT_ACCESS_REVOKED");
        request(d).andExpect(status().is2xxSuccessful()); var queued=job(job);
        request(d).andExpect(status().is2xxSuccessful()); assertThat(job(job)).isEqualTo(queued);
        var lease=repo.claimOcr(UUID.randomUUID(),600).orElseThrow(); var running=job(job);
        request(d).andExpect(status().is2xxSuccessful()); assertThat(job(job)).isEqualTo(running);
        complete(lease); var done=job(job);
        request(d).andExpect(status().is2xxSuccessful()); assertThat(job(job)).isEqualTo(done);
    }

    @Test void unauthorizedOrOldRevisionCannotResumeEvenThroughRepository() throws Exception {
        var d=document(); long id=d.run();
        db.update("UPDATE rnw_doc_analysis_candidate SET check_state='OCR_FAILED' WHERE analysis_id=?",id);
        db.update("UPDATE rnw_doc_analysis_page SET ocr_state='FAILED' WHERE analysis_id=?",id);
        long job=failedJob(id,1,"DOCUMENT_ACCESS_REVOKED"); var before=job(job);
        share(d,null).andExpect(status().isOk()); repo.resumeAccessRevokedOcr(id); assertThat(job(job)).isEqualTo(before);
        share(d,10L).andExpect(status().isOk());
        db.update("UPDATE customer_project SET created_by=1002 WHERE id=10");
        repo.resumeAccessRevokedOcr(id); assertThat(job(job)).isEqualTo(before);
        db.update("UPDATE customer_project SET created_by=1001 WHERE id=10");
        long revision=db.queryForObject("INSERT INTO rnw_material_revision(material_id,revision_no,status,created_by,consultant_project_id) VALUES(?,2,'REGISTERED',1000,10) RETURNING id",Long.class,d.material());
        db.update("UPDATE rnw_material SET current_revision_id=? WHERE id=?",revision,d.material());
        repo.resumeAccessRevokedOcr(id); assertThat(job(job)).isEqualTo(before);
        assertThat(repo.candidates(id).get(0).checkState()).isEqualTo("OCR_FAILED");
    }

    @Test void resettingCandidatesRollsBackJobAndPageTogetherOnFailure() throws Exception {
        var d=document(); long id=d.run();
        db.update("UPDATE rnw_doc_analysis_candidate SET check_state='OCR_FAILED' WHERE analysis_id=?",id);
        db.update("UPDATE rnw_doc_analysis_page SET ocr_state='FAILED' WHERE analysis_id=?",id);
        long job=failedJob(id,1,"DOCUMENT_ACCESS_REVOKED"); var before=job(job);
        db.execute("ALTER TABLE rnw_doc_analysis_candidate ADD CONSTRAINT synthetic_ocr_resume_failure CHECK (check_state <> 'IMAGE_ONLY')");
        try {
            assertThatThrownBy(()->repo.resumeAccessRevokedOcr(id)).isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("synthetic_ocr_resume_failure");
        } finally { db.execute("ALTER TABLE rnw_doc_analysis_candidate DROP CONSTRAINT synthetic_ocr_resume_failure"); }
        assertThat(job(job)).isEqualTo(before);
        assertThat(repo.pages(id).get(0).ocrState()).isEqualTo("FAILED");
        assertThat(repo.candidates(id).get(0).checkState()).isEqualTo("OCR_FAILED");
    }
}
