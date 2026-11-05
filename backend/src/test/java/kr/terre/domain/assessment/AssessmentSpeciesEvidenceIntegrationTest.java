package kr.terre.domain.assessment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import kr.terre.domain.assessment.application.AssessmentSpeciesEvidenceService;
import kr.terre.domain.assessment.application.AssessmentSpeciesEvidenceService.Prepared;
import kr.terre.domain.assessment.application.AssessmentSpeciesEvidenceService.View;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.domain.species.model.DocumentSpeciesScreener;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/** 테스트 전용 진단 실행자와 실제 저장·조회 모듈을 연결한다. 운영 진단 API를 대신 구현하지 않는다. */
@Tag("integration")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Import(AssessmentSpeciesEvidenceIntegrationTest.Wiring.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class AssessmentSpeciesEvidenceIntegrationTest {
    private static final String SCHEMA="species_evidence_it_"+UUID.randomUUID().toString().replace("-","");
    private static final Actor STAFF=new Actor(1000,MemberRole.CONSULTANT,null);
    private static final Actor CORP=new Actor(101,MemberRole.CORP,100L);
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AssessmentSpeciesEvidenceService evidence;
    @Autowired SyntheticDiagnosis runner;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean TokenStore tokenStore;
    @MockitoBean DocumentSpeciesScreener documentScreener;

    @DynamicPropertySource static void isolate(DynamicPropertyRegistry p) {
        String url=System.getenv("SPRING_DATASOURCE_URL");
        if(url==null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_tiles_test(?:\\?.*)?"))
            throw new IllegalStateException("전용 로컬·CI terre_tiles_test DB만 사용합니다.");
        p.add("spring.datasource.url",()->url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA+",public");
        p.add("spring.datasource.username",()->System.getenv("SPRING_DATASOURCE_USERNAME"));
        p.add("spring.datasource.password",()->System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD",""));
        p.add("spring.flyway.schemas",()->SCHEMA); p.add("spring.flyway.default-schema",()->SCHEMA);
        p.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
        p.add("terre.company-dir",()->Path.of("build",SCHEMA,"empty-company").toAbsolutePath().toString());
        p.add("terre.company-mapping-file",()->""); p.add("terre.admin-password",()->"");
        p.add("terre.upload-dir",()->Path.of("build",SCHEMA,"uploads").toAbsolutePath().toString());
    }

    @BeforeEach void fixtures() {
        assertThat(db.queryForObject("SELECT current_schema()",String.class)).isEqualTo(SCHEMA);
        db.execute("DROP TRIGGER IF EXISTS reject_species_finding ON spatial_finding");
        db.execute("TRUNCATE organization,member,admin_region,species CASCADE");
        db.update("INSERT INTO organization(id,name,contract_status) VALUES(100,'합성 기업','ACTIVE'),(200,'다른 합성 기업','ACTIVE')");
        db.update("""
                INSERT INTO member(id,org_id,email,password_hash,name,role,status) VALUES
                (1000,NULL,'staff@example.test','unused','합성 컨설턴트','CONSULTANT','ACTIVE'),
                (101,100,'corp@example.test','unused','합성 기업 담당자','CORP','ACTIVE')
                """);
        db.update("""
                INSERT INTO admin_region(code,name,full_name,level,geom,source) VALUES
                ('1101000100','합성동','합성동','EMD',ST_Multi(ST_MakeEnvelope(126.99,34.99,127.01,35.01,4326)),'합성'),
                ('1101000200','다른동','다른동','EMD',ST_Multi(ST_MakeEnvelope(127.01,34.99,127.1,35.01,4326)),'합성')
                """);
        db.update("INSERT INTO customer_project(id,org_id,region_code,start_month,created_by) VALUES(10,100,'1101000100','2026-01',1000)");
        db.update("""
                INSERT INTO species(ktsn,korean_name,scientific_name,taxon_group,endangered_grade,source) VALUES
                ('T100','합성 I급','Testus one','TEST','I','합성'),('T200','합성 II급','Testus two','TEST','II','합성'),
                ('T300','후보만 있는 종','Testus candidate','TEST','I','합성'),('TC','합성 일반종','Testus common','TEST',NULL,'합성'),
                ('T400','좌표 없는 종','Testus missing','TEST','I','합성'),('T500','먼 관측 종','Testus far','TEST','I','합성')
                """);
        db.update("""
                INSERT INTO species_candidate(id,region_code,ktsn,species_name,source_kind,source_label,source_ref) VALUES
                (1,'1101000100','T100','합성 I급','PUBLIC_RECORD','합성 공개자료','1'),
                (2,'1101000100','T100','합성 I급','DOCUMENT','합성 문서','p.1'),
                (3,'1101000100','T300','후보만 있는 종','PUBLIC_RECORD','합성 공개자료','3'),
                (4,'1101000200','T200','합성 II급','PUBLIC_RECORD','다른 지역 근거','4'),
                (5,'1101000100',NULL,'미매칭 후보','DOCUMENT','합성 문서','p.5'),
                (6,'1101000100','TC','합성 일반종','MANUAL','합성 입력','6')
                """);
        observation(1,"T100",127.0); observation(2,"T100",127.001);
        observation(3,"TC",127.001); observation(4,"T200",127.03);
        observation(5,"T400",null); observation(6,"T500",127.07); observation(7,null,127.0);
        db.update("""
                INSERT INTO site(id,org_id,name,region_code,geom) VALUES
                (1,100,'합성 사업장','1101000200',ST_SetSRID(ST_MakePoint(127,35),4326)),
                (2,200,'다른 기업 사업장','1101000100',ST_SetSRID(ST_MakePoint(127,35),4326))
                """);
        db.update("INSERT INTO pressure_type(code,name,driver,sort) VALUES('TEST_P','합성 압력','합성',999) ON CONFLICT DO NOTHING");
    }
    @AfterAll void cleanup() { db.execute("DROP SCHEMA "+SCHEMA+" CASCADE"); }
    @AfterEach void clearSecurity() { SecurityContextHolder.clearContext(); }

    @Test void 업로드한_문서_후보의_검토가_다음_진단에만_반영된다() throws Exception {
        db.execute("ALTER TABLE species_candidate ALTER COLUMN id RESTART WITH 5001");
        when(documentScreener.extract(any(), anyString(), anyList())).thenReturn(new DocumentSpeciesScreener.Result(
                "PDF", 1, DocumentSpeciesScreener.EXTRACTOR, List.of(
                        new DocumentSpeciesScreener.Mention("T100", "합성 I급", "I", "p.1", 1, null),
                        new DocumentSpeciesScreener.Mention("T300", "후보만 있는 종", "I", "p.1", 1, null)), List.of()));
        var file = new MockMultipartFile("file", "review.pdf", "application/pdf",
                "%PDF-1.7\nsynthetic candidate fixture".getBytes(StandardCharsets.UTF_8));
        var uploaded = mvc.perform(multipart("/api/v1/projects/10/candidates/document").file(file)
                        .with(authentication(token(STAFF))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsByteArray();
        assertThat(json.readTree(uploaded).path("created").asInt()).isEqualTo(2);
        var observed = uploadedCandidate("T100");
        var documentOnly = uploadedCandidate("T300");
        var listed = mvc.perform(get("/api/v1/candidates?projectId=10&sourceKind=DOCUMENT")
                        .with(authentication(token(STAFF))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(json.readTree(listed)).hasSize(2).allSatisfy(row -> {
            assertThat(row.path("status").asString()).isEqualTo("UNREVIEWED");
            assertThat(row.path("sourceRef").asString()).isEqualTo("p.1");
        });
        mvc.perform(get("/api/v1/candidates/{id}/file", observed).with(authentication(token(STAFF))))
                .andExpect(status().isOk()).andExpect(content().bytes(file.getBytes()));

        long unreviewed = runner.run(1, p->{}, id->{});
        assertThat(species(read(STAFF, unreviewed), "T100").verification()).isEqualTo("PREDICTED");
        long observationCount = count("species_observation");
        review(observed, "KEEP", null);
        review(documentOnly, "KEEP", null);
        long approved = runner.run(1, p->{}, id->{});
        var verified = read(STAFF, approved);
        assertThat(verified.summary().endangeredVerified()).isOne();
        assertThat(species(verified, "T100").verification()).isEqualTo("VERIFIED");
        assertThat(verified.species()).noneMatch(row -> row.ktsn().equals("T300"));
        assertThat(count("species_observation")).isEqualTo(observationCount);
        assertThat(species(read(CORP, approved), "T100").nearestM()).isNull();
        assertThat(species(read(STAFF, unreviewed), "T100").verification()).isEqualTo("PREDICTED");

        String approvedSnapshot = digest(approved);
        review(observed, "NEED_MORE", "원문 재확인");
        long withdrawn = runner.run(1, p->{}, id->{});
        assertThat(read(STAFF, withdrawn).summary().endangeredVerified()).isZero();
        assertThat(species(read(STAFF, withdrawn), "T100").verification()).isEqualTo("PREDICTED");
        assertThat(digest(approved)).isEqualTo(approvedSnapshot);
    }

    private long uploadedCandidate(String ktsn) {
        return db.queryForObject("SELECT id FROM species_candidate WHERE project_id=10 AND source_kind='DOCUMENT' AND ktsn=?",
                Long.class, ktsn);
    }

    @Test void 후보_승인_후_새_진단의_신뢰도와_출처가_저장되고_재조회된다() throws Exception {
        long first=runner.run(1,p->{},id->{});
        assertThat(read(STAFF,first).summary().endangeredVerified()).isZero();
        review(1,"KEEP",null);
        long second=runner.run(1,p->{},id->{});
        View saved=read(STAFF,second);
        assertThat(saved.snapshotStatus()).isEqualTo("RECORDED");
        assertThat(saved.summary().speciesWithinCore()).isEqualTo(2);
        assertThat(saved.summary().endangeredWithinCore()).isOne();
        assertThat(saved.summary().endangeredVerified()).isOne();
        assertThat(species(saved,"T100").verification()).isEqualTo("VERIFIED");
        assertThat(species(saved,"T100").source()).contains("근거 검토 승인");
        assertThat(species(saved,"T200").verification()).isEqualTo("PREDICTED");
        assertThat(db.queryForObject("SELECT summary->>'endangeredVerified' FROM assessment WHERE id=?",String.class,second)).isEqualTo("1");
        assertThat(db.queryForObject("SELECT summary->>'locationLevel' FROM assessment WHERE id=?",String.class,second)).isEqualTo("LOW");
        assertThat(json.readTree(db.queryForObject("SELECT summary->'locationReasons' FROM assessment WHERE id=?",String.class,second)))
                .hasSize(2);
        assertThat(db.queryForList("SELECT verification FROM pressure_result WHERE assessment_id=?",String.class,second))
                .containsExactly("PREDICTED");
        assertThat(read(STAFF,first).summary().endangeredVerified()).isZero();
    }

    @Test void 승인해제는_새_진단에만_반영하고_과거_진단과_보고서는_보존한다() throws Exception {
        review(1,"KEEP",null); review(2,"KEEP",null);
        long approved=runner.run(1,p->{},id->{});
        db.update("INSERT INTO framework(code,name) VALUES('TEST_FRAME','합성 보고서 기준') ON CONFLICT DO NOTHING");
        long report=db.queryForObject("""
                INSERT INTO report_snapshot(org_id,framework_code,format,status,data,created_by,site_id)
                VALUES(100,'TEST_FRAME','PDF','DONE',jsonb_build_object('assessmentId',?::bigint,'verification','VERIFIED'),1000,1)
                RETURNING id
                """,Long.class,approved);
        String reportBefore=db.queryForObject("SELECT to_jsonb(r)::text FROM report_snapshot r WHERE id=?",String.class,report);
        String before=digest(approved);
        review(1,"EXCLUDED","공개 후보 제외");
        assertThat(read(STAFF,runner.run(1,p->{},id->{})).summary().endangeredVerified()).isOne();
        review(2,"NEED_MORE","문서 재확인");
        long withdrawn=runner.run(1,p->{},id->{});
        assertThat(species(read(STAFF,withdrawn),"T100").verification()).isEqualTo("PREDICTED");
        assertThat(read(STAFF,withdrawn).summary().endangeredVerified()).isZero();
        assertThat(digest(approved)).isEqualTo(before);
        assertThat(db.queryForObject("SELECT to_jsonb(r)::text FROM report_snapshot r WHERE id=?",String.class,report)).isEqualTo(reportBefore);
        assertThat(species(read(STAFF,approved),"T100").verification()).isEqualTo("VERIFIED");
    }

    @Test void 다른읍면동_미매칭_후보만있는종은_실제관측의_승인으로_바뀌지_않는다() throws Exception {
        for(long id:List.of(3L,4L,5L)) review(id,"KEEP",null);
        View view=read(STAFF,runner.run(1,p->{},id->{}));
        assertThat(view.summary().endangeredVerified()).isZero();
        assertThat(view.species().stream().map(AssessmentSpeciesEvidenceService.Species::ktsn))
                .containsExactlyInAnyOrder("T100","T200","TC");
        assertThat(species(view,"T200").verification()).isEqualTo("PREDICTED");
    }

    @Test void 관측이_없으면_승인후에도_종_발견과_조사완료를_만들지_않는다() throws Exception {
        db.update("DELETE FROM species_observation"); review(1,"KEEP",null);
        long id=runner.run(1,p->{},n->{});
        assertThat(read(STAFF,id).species()).isEmpty();
        assertThat(read(STAFF,id).summary().endangeredVerified()).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM species_observation",Long.class)).isZero();
        assertThat(db.queryForObject("SELECT summary->>'speciesSurveyed' FROM assessment WHERE id=?",String.class,id)).isEqualTo("false");
    }

    @Test void 일반종만_관측되어도_실제관측으로_남기고_보호종_승인수는_0이다() throws Exception {
        db.update("DELETE FROM species_observation WHERE ktsn IS DISTINCT FROM 'TC'"); review(6,"KEEP",null);
        View view=read(STAFF,runner.run(1,p->{},id->{}));
        assertThat(view.summary().speciesWithinCore()).isOne();
        assertThat(view.summary().endangeredWithinCore()).isZero();
        assertThat(view.summary().endangeredVerified()).isZero();
        assertThat(view.species()).hasSize(1);
    }

    @Test void 기업은_관측거리와_반경을_받지_않고_다른기업_진단은_404다() throws Exception {
        review(1,"KEEP",null);
        long id=runner.run(1,p->{},n->{});
        View corp=read(CORP,id);
        assertThat(corp.species()).allSatisfy(s->{ assertThat(s.nearestM()).isNull(); assertThat(s.withinRadiusM()).isNull(); });
        assertThat(species(corp,"T100").verification()).isEqualTo("VERIFIED");
        assertThat(species(read(STAFF,id),"T100").nearestM()).isZero();
        long foreign=runner.run(2,p->{},n->{});
        assertThatThrownBy(()->read(CORP,foreign)).isInstanceOfSatisfying(CustomException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND));
        String summary=db.queryForObject("SELECT summary::text FROM assessment WHERE id=?",String.class,id);
        assertThat(summary).doesNotContain("\"nearestM\"","\"withinRadiusM\"","\"lat\"","\"lng\"","\"geom\"","\"records\"");
    }

    @Test void 종_목록_변경후에도_당시_명칭_등급과_신뢰도를_재조회한다() throws Exception {
        review(1,"KEEP",null); long id=runner.run(1,p->{},n->{});
        View before=read(STAFF,id);
        db.update("UPDATE species SET korean_name='바뀐 이름',scientific_name='Changed',taxon_group='CHANGED',endangered_grade=NULL WHERE ktsn='T100'");
        review(1,"EXCLUDED","나중에 제외");
        assertThat(read(STAFF,id)).isEqualTo(before);
    }

    @Test void 진단_도중_승인이_바뀌어도_동일한_읽기_스냅샷으로_저장한다() throws Exception {
        var executor=Executors.newSingleThreadExecutor();
        try {
            long id=runner.run(1,p->{
                try { executor.submit(()->{ review(1,"KEEP",null); return null; }).get(15,TimeUnit.SECONDS); }
                catch(Exception e) { throw new IllegalStateException(e); }
            },n->{});
            assertThat(read(STAFF,id).summary().endangeredVerified()).isZero();
            assertThat(read(STAFF,runner.run(1,p->{},n->{})).summary().endangeredVerified()).isOne();
        } finally { executor.shutdownNow(); }
    }

    @Test void 신뢰도_후속저장이_실패하면_진단과_압력과_근거를_함께_롤백한다() {
        assertThatThrownBy(()->runner.run(1,p->{},id->{ throw new IllegalStateException("synthetic failure after evidence"); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(count("assessment")).isZero(); assertThat(count("spatial_finding")).isZero(); assertThat(count("pressure_result")).isZero();
    }

    @ParameterizedTest @ValueSource(strings={"RAISE EXCEPTION 'synthetic failure' USING DETAIL='SYNTHETIC_SPECIES_PRIVATE_RAW';","RETURN NULL;"})
    void 근거_중간삽입_실패나_누락은_전체롤백하고_DB_원문을_남기지_않는다(String statement,CapturedOutput output) {
        db.execute("CREATE OR REPLACE FUNCTION reject_species_test() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "+statement+" END $$");
        db.execute("CREATE TRIGGER reject_species_finding BEFORE INSERT ON spatial_finding FOR EACH ROW WHEN (NEW.ref_id='T200') EXECUTE FUNCTION reject_species_test()");
        assertThatThrownBy(()->runner.run(1,p->{},id->{})).isInstanceOfSatisfying(CustomException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
        assertThat(count("assessment")).isZero(); assertThat(count("spatial_finding")).isZero(); assertThat(count("pressure_result")).isZero();
        assertThat(output.getAll()).doesNotContain("SYNTHETIC_SPECIES_PRIVATE_RAW");
    }

    @Test void 과거진단과_이미고정된진단과_중복저장은_거절한다() {
        long old=insertDraft(db,1);
        String before=db.queryForObject("SELECT to_jsonb(a)::text FROM assessment a WHERE id=?",String.class,old);
        var tx=transaction(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(()->tx.execute(s->{ var p=evidence.prepare(35,127,List.of(1000,3000,5000),1000); evidence.save(old,p); return null; }))
                .isInstanceOfSatisfying(CustomException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SPECIES_EVIDENCE_CONFLICT));
        assertThat(db.queryForObject("SELECT to_jsonb(a)::text FROM assessment a WHERE id=?",String.class,old)).isEqualTo(before);
        assertThatThrownBy(()->tx.execute(s->{var p=evidence.prepare(35,127,List.of(1000,3000,5000),1000); long id=insertDraft(db,1);
            db.update("UPDATE assessment SET result_snapshot='{}' WHERE id=?",id); evidence.save(id,p); return null;})).isInstanceOf(CustomException.class);
        assertThatThrownBy(()->tx.execute(s->{var p=evidence.prepare(35,127,List.of(1000,3000,5000),1000); long id=insertDraft(db,1);
            evidence.save(id,p); evidence.save(id,p); return null;})).isInstanceOf(CustomException.class);
        assertThat(count("assessment")).isOne(); assertThat(count("spatial_finding")).isZero();
    }

    @Test void 다른_트랜잭션의_준비값과_낮은_격리수준은_저장하지_않는다() {
        var tx=transaction(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        Prepared prior=tx.execute(s->evidence.prepare(35,127,List.of(1000,3000,5000),1000));
        assertThatThrownBy(()->tx.execute(s->{evidence.save(insertDraft(db,1),prior); return null;})).isInstanceOf(CustomException.class);
        assertThatThrownBy(()->transaction(TransactionDefinition.ISOLATION_READ_COMMITTED).execute(s->
                evidence.prepare(35,127,List.of(1000),1000))).isInstanceOf(CustomException.class);
        var readOnly=transaction(TransactionDefinition.ISOLATION_REPEATABLE_READ); readOnly.setReadOnly(true);
        assertThatThrownBy(()->readOnly.execute(s->evidence.prepare(35,127,List.of(1000),1000))).isInstanceOf(CustomException.class);
        assertThatThrownBy(()->evidence.prepare(35,127,List.of(1000),1000)).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(count("assessment")).isZero();
    }

    @Test void 미보존_과거값을_현재자료로_채우지_않고_기록된_신뢰도만_읽는다() throws Exception {
        long old=insertDraft(db,1);
        db.update("INSERT INTO spatial_finding(assessment_id,kind,ref_id,label,verification) VALUES(?,'SPECIES','T100','당시 이름','PREDICTED')",old);
        review(1,"KEEP",null);
        View view=read(STAFF,old);
        assertThat(view.snapshotStatus()).isEqualTo("UNRECORDED"); assertThat(view.summary()).isNull();
        assertThat(view.species()).hasSize(1);
        var row=view.species().get(0);
        assertThat(row.koreanName()).isEqualTo("당시 이름"); assertThat(row.verification()).isEqualTo("PREDICTED");
        assertThat(row.grade()).isNull(); assertThat(row.scientificName()).isNull(); assertThat(row.nearestM()).isNull();
        db.update("UPDATE spatial_finding SET distance_m=123.4 WHERE assessment_id=?",old);
        assertThat(read(STAFF,old).species().get(0).nearestM()).isEqualByComparingTo("123.4");
    }

    @Test void 다른기업_손상자료는_해석하기_전에_404로_거절한다() {
        long foreign=insertDraft(db,2);
        db.update("UPDATE assessment SET summary=jsonb_build_object('speciesEvidence','broken') WHERE id=?",foreign);
        assertThatThrownBy(()->read(CORP,foreign)).isInstanceOfSatisfying(CustomException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND));
        assertThatThrownBy(()->read(STAFF,999999)).isInstanceOfSatisfying(CustomException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ASSESSMENT_NOT_FOUND));
    }

    @ParameterizedTest @ValueSource(strings={"null","{}","{\"version\":2}","\"broken\""})
    void 손상된_당시값을_현재자료로_대체하지_않는다(String metadata) {
        long id=insertDraft(db,1);
        db.update("UPDATE assessment SET summary=jsonb_build_object('speciesEvidence',?::jsonb) WHERE id=?",metadata,id);
        assertThatThrownBy(()->read(STAFF,id)).isInstanceOfSatisfying(CustomException.class,
                e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test void 이미있는_승인_근거문장은_중복으로_덧붙이지_않는다() throws Exception {
        review(1,"KEEP",null);
        long id=runner.run(1,p->{},n->{});
        var tx=transaction(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        long second=tx.execute(s->{var p=evidence.prepare(35,127,List.of(1000,3000,5000),1000); long fresh=insertDraft(db,1);
            db.update("UPDATE assessment SET summary=jsonb_set(summary,'{locationReasons}',?::jsonb) WHERE id=?",
                    json.writeValueAsString(p.evidence().approvalReasons()),fresh); evidence.save(fresh,p); return fresh;});
        assertThat(json.readTree(db.queryForObject("SELECT summary->'locationReasons' FROM assessment WHERE id=?",String.class,second))).hasSize(1);
        assertThat(read(STAFF,id).summary()).isEqualTo(read(STAFF,second).summary());
    }

    @ParameterizedTest @ValueSource(strings={"{\"locationReasons\":42}","[]"})
    void 잘못된_진단_요약을_덮어쓰지_않는다(String summary) {
        var tx=transaction(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(()->tx.execute(s->{var p=evidence.prepare(35,127,List.of(1000,3000,5000),1000);
            long id=insertDraft(db,1); db.update("UPDATE assessment SET summary=?::jsonb WHERE id=?",summary,id); evidence.save(id,p); return null;}))
                .isInstanceOf(CustomException.class);
        assertThat(count("assessment")).isZero();
    }

    @ParameterizedTest @ValueSource(strings={"point","radii","revision"})
    void 진단에_저장된_대표점_반경_입력버전이_준비값과_다르면_거절한다(String mismatch) {
        var tx=transaction(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(()->tx.execute(s->{
            var p=evidence.prepare(mismatch.equals("point")?35.0001:35,127,List.of(1000,3000,5000),1000);
            long id=insertDraft(db,1);
            if(mismatch.equals("radii")) db.update("UPDATE assessment SET radius_m='{1000}' WHERE id=?",id);
            if(mismatch.equals("revision")) db.update("UPDATE site SET activity_note='changed' WHERE id=1");
            evidence.save(id,p); return null;
        })).isInstanceOfSatisfying(CustomException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SPECIES_EVIDENCE_CONFLICT));
        assertThat(count("assessment")).isZero(); assertThat(count("spatial_finding")).isZero();
    }

    private void observation(int row,String ktsn,Double lng) {
        db.update("""
                INSERT INTO species_observation(project_id,upload_no,row_no,species_name,ktsn,observed_on,observed_precision,geom)
                VALUES(10,1,?,'합성 관측',?,'2024-01-01','DAY',CASE WHEN ?::float8 IS NULL THEN NULL ELSE ST_SetSRID(ST_MakePoint(?,35),4326) END)
                """,row,ktsn,lng,lng);
    }
    private void review(long id,String state,String comment) throws Exception {
        mvc.perform(put("/api/v1/candidates/{id}/review",id).with(authentication(token(STAFF)))
                .contentType("application/json").content(json.writeValueAsString(Map.of("status",state,"comment",comment==null?"":comment))))
                .andExpect(status().isOk());
    }
    private View read(Actor actor,long id) {
        SecurityContextHolder.getContext().setAuthentication(token(actor));
        try { return evidence.read(actor,id); } finally { SecurityContextHolder.clearContext(); }
    }
    private static ActorAuthenticationToken token(Actor actor) {
        return new ActorAuthenticationToken(Jwt.withTokenValue("synthetic").header("alg","none").subject(""+actor.memberId()).build(),
                List.of(new SimpleGrantedAuthority("ROLE_"+actor.role())),actor);
    }
    private AssessmentSpeciesEvidenceService.Species species(View view,String ktsn) {
        return view.species().stream().filter(s->s.ktsn().equals(ktsn)).findFirst().orElseThrow();
    }
    private TransactionTemplate transaction(int isolation) {
        var tx=new TransactionTemplate(transactions); tx.setIsolationLevel(isolation); return tx;
    }
    private long count(String table) { return db.queryForObject("SELECT count(*) FROM "+table,Long.class); }
    private String digest(long id) {
        return db.queryForObject("SELECT to_jsonb(a)::text FROM assessment a WHERE id=?",String.class,id)
                +db.queryForList("SELECT to_jsonb(f)::text FROM spatial_finding f WHERE assessment_id=? ORDER BY id",String.class,id);
    }
    private static long insertDraft(JdbcTemplate db,long site) {
        return db.queryForObject("""
                INSERT INTO assessment(site_id,created_by,radius_m,site_input_revision,summary,spatial,settings)
                SELECT id,1000,'{1000,3000,5000}',input_revision,
                  '{"locationLevel":"LOW","groupCounts":{"FIRST":0},"locationReasons":["기존 판정 근거"],"speciesSurveyed":false}'::jsonb,
                  '{"existing":"spatial"}'::jsonb,'{"existing":"settings"}'::jsonb FROM site WHERE id=? RETURNING assessment.id
                """,Long.class,site);
    }

    @TestConfiguration static class Wiring {
        @Bean SyntheticDiagnosis syntheticDiagnosis(JdbcTemplate db,AssessmentSpeciesEvidenceService evidence) {
            return new SyntheticDiagnosis(db,evidence);
        }
    }
    static class SyntheticDiagnosis {
        private final JdbcTemplate db; private final AssessmentSpeciesEvidenceService evidence;
        SyntheticDiagnosis(JdbcTemplate db,AssessmentSpeciesEvidenceService evidence) { this.db=db; this.evidence=evidence; }
        @Transactional(isolation=Isolation.REPEATABLE_READ)
        public long run(long site,Consumer<Prepared> afterPrepare,Consumer<Long> afterSave) {
            db.queryForObject("SELECT input_revision FROM site WHERE id=? FOR UPDATE",Long.class,site);
            Prepared prepared=evidence.prepare(35,127,List.of(1000,3000,5000),1000);
            afterPrepare.accept(prepared);
            long id=insertDraft(db,site);
            db.update("INSERT INTO pressure_result(assessment_id,pressure_code,score,level,verification) VALUES(?,'TEST_P',2,'H','PREDICTED')",id);
            evidence.save(id,prepared); afterSave.accept(id);
            db.update("UPDATE assessment SET result_snapshot='{\"synthetic\":true}'::jsonb WHERE id=?",id);
            return id;
        }
    }
}
