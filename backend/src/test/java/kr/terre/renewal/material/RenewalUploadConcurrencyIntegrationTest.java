package kr.terre.renewal.material;

import static org.assertj.core.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.docai.DocAnalysisWorker;
import kr.terre.renewal.docai.DocScreeningClient;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Actual service/row locks/local AttachmentStore, with synthetic bytes in a dedicated test schema. */
@Tag("integration") @SpringBootTest @DirtiesContext @TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RenewalUploadConcurrencyIntegrationTest {
    static final String SCHEMA="renewal_upload_"+UUID.randomUUID().toString().replace("-","");
    static final Actor CORP=new Actor(1000,"CORP",100L,"PRO","uploads@example.invalid","검증 담당",false);
    static final Actor OTHER=new Actor(1001,"CORP",200L,"PRO","other@example.invalid","다른 기업",false);
    @Autowired JdbcTemplate db;
    @Autowired MaterialUploadService uploads;
    @Autowired MaterialService materials;
    @Autowired AttachmentStore store;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean TokenStore tokens;
    @MockitoBean DocScreeningClient screening;
    @MockitoBean DocAnalysisWorker worker;
    ExecutorService pool;

    @DynamicPropertySource static void isolated(DynamicPropertyRegistry p) {
        String url=System.getenv("RENEWAL_AUX_JDBC_URL");
        if(url==null)url=System.getenv("SPRING_DATASOURCE_URL");
        if(url==null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_(?:renewal|tiles)_test(?:\\?.*)?"))
            throw new IllegalStateException("A dedicated local/CI terre renewal or tiles test database is required");
        String testUrl=url;
        p.add("spring.datasource.url",()->testUrl+(testUrl.contains("?")?"&":"?")+"currentSchema="+SCHEMA+",public&ApplicationName="+SCHEMA);
        p.add("spring.flyway.schemas",()->SCHEMA);p.add("spring.flyway.default-schema",()->SCHEMA);
        p.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
        p.add("spring.datasource.hikari.connection-init-sql",()->"SET statement_timeout = '20s'");
        p.add("terre.company-dir",()->Path.of("build",SCHEMA,"empty-company").toAbsolutePath().toString());
        p.add("terre.company-mapping-file",()->"");p.add("terre.admin-password",()->"");
        p.add("terre.upload-dir",()->Path.of("build",SCHEMA,"uploads").toAbsolutePath().toString());
        p.add("terre.storage.kind",()->"local");p.add("renewal.enabled",()->true);
    }
    @BeforeEach void fixtures() {
        assertThat(db.queryForObject("SELECT current_schema()",String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member CASCADE");
        db.update("INSERT INTO organization(id,name,contract_status,plan) VALUES(100,'업로드 검증 기업','ACTIVE','PRO'),(200,'다른 기업','ACTIVE','PRO')");
        db.update("INSERT INTO member(id,email,password_hash,name,role,status,org_id) VALUES(1000,'uploads@example.invalid','unused','검증 담당','CORP','ACTIVE',100),(1001,'other@example.invalid','unused','다른 기업','CORP','ACTIVE',200)");
        db.update("INSERT INTO site(id,org_id,name,geom) VALUES(1,100,'검증 사업장',ST_SetSRID(ST_MakePoint(127,35),4326))");
        pool=Executors.newFixedThreadPool(2);
        authenticate();
    }
    @AfterEach void release() throws Exception {
        SecurityContextHolder.clearContext();
        pool.shutdownNow();assertThat(pool.awaitTermination(25,TimeUnit.SECONDS)).isTrue();
    }
    @AfterAll void cleanup() { db.execute("DROP SCHEMA "+SCHEMA+" CASCADE"); }

    record Uploaded(UUID token,String key,byte[] bytes) {}
    Uploaded completed() throws Exception {
        var buffer=new ByteArrayOutputStream();var document=new com.lowagie.text.Document();
        com.lowagie.text.pdf.PdfWriter.getInstance(document,buffer);
        document.open();document.add(new com.lowagie.text.Paragraph("Synthetic upload concurrency source"));document.close();
        byte[] bytes=buffer.toByteArray();
        UUID token=UUID.fromString(uploads.start(CORP,"source.pdf",bytes.length).token());
        uploads.chunk(CORP,token,0,new ByteArrayInputStream(bytes));uploads.complete(CORP,token);
        return new Uploaded(token,db.queryForObject("SELECT storage_path FROM rnw_material_upload WHERE token=?",String.class,token),bytes);
    }
    MaterialViews.MaterialDetail register(Uploaded u) {
        return materials.create(CORP,1,new MaterialViews.MaterialRequest("DOCUMENT",null,null,null,null,
                List.of(new MaterialViews.FileRef(u.token().toString(),"ORIGINAL")),List.of(),"검증 문서")).material();
    }
    void assertOriginal(Uploaded u) throws Exception {
        try(var local=store.open(u.key()).orElseThrow()) { assertThat(Files.readAllBytes(local.path())).isEqualTo(u.bytes()); }
    }
    TransactionTemplate tx() { return new TransactionTemplate(transactions); }
    static void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(new ActorAuthenticationToken(
                Jwt.withTokenValue("isolated-synthetic").header("alg","none").subject("1000").build(),
                List.of(new SimpleGrantedAuthority("ROLE_CORP")),CORP.toNative()));
    }
    static <T> T asCorp(Callable<T> action) throws Exception {
        authenticate();try{return action.call();}finally{SecurityContextHolder.clearContext();}
    }
    static void await(CountDownLatch latch) {
        try { assertThat(latch.await(15,TimeUnit.SECONDS)).isTrue(); }
        catch(InterruptedException e) { Thread.currentThread().interrupt();throw new AssertionError(e); }
    }
    void awaitUploadRowLock() throws Exception {
        long until=System.nanoTime()+Duration.ofSeconds(10).toNanos();
        while(System.nanoTime()<until) {
            Boolean waiting=db.queryForObject("SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE datname=current_database() AND application_name=? AND wait_event_type='Lock' AND query LIKE '%rnw_material_upload%' AND query NOT LIKE '%pg_stat_activity%')",Boolean.class,SCHEMA);
            if(Boolean.TRUE.equals(waiting))return;
            Thread.sleep(15);
        }
        fail("The competing upload statement did not wait on the test row lock");
    }
    HttpStatus cancelStatus(UUID token) throws Exception {
        try { uploads.cancel(CORP,token);return HttpStatus.NO_CONTENT; }
        catch(ApiException e) { return e.getStatus(); }
    }

    @Test void registrationWinsAndConcurrentCancellationPreservesCommittedOriginal() throws Exception {
        var u=completed();var registered=new CountDownLatch(1);var finish=new CountDownLatch(1);
        Future<MaterialViews.MaterialDetail> registration=pool.submit(()->asCorp(()->tx().execute(status->{var detail=register(u);registered.countDown();await(finish);return detail;})));
        try {
            await(registered);
            Future<HttpStatus> cancellation=pool.submit(()->cancelStatus(u.token()));
            awaitUploadRowLock();finish.countDown();
            var detail=registration.get(15,TimeUnit.SECONDS);
            assertThat(cancellation.get(15,TimeUnit.SECONDS)).isEqualTo(HttpStatus.CONFLICT);
            assertThat(materials.detail(CORP,detail.summary().id(),null).files()).hasSize(1);
            assertThat(db.queryForObject("SELECT status FROM rnw_material_upload WHERE token=?",String.class,u.token())).isEqualTo("USED");
            assertOriginal(u);
        } finally { finish.countDown(); }
    }

    @Test void cancellationWinsAndRegistrationRollsBackWithoutDanglingMaterial() throws Exception {
        var u=completed();var deleted=new CountDownLatch(1);var finish=new CountDownLatch(1);
        Future<?> cancellation=pool.submit(()->tx().executeWithoutResult(status->{
            try { uploads.cancel(CORP,u.token()); }catch(Exception e){throw new RuntimeException(e);}
            deleted.countDown();await(finish);
        }));
        try {
            await(deleted);assertOriginal(u); // Still present before cancellation commits.
            Future<MaterialViews.MaterialDetail> registration=pool.submit(()->asCorp(()->register(u)));
            awaitUploadRowLock();finish.countDown();cancellation.get(15,TimeUnit.SECONDS);
            assertThatThrownBy(()->registration.get(15,TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class)
                    .satisfies(e->assertThat(((ApiException)e.getCause()).getStatus()).isEqualTo(HttpStatus.CONFLICT));
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_material",Integer.class)).isZero();
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_file",Integer.class)).isZero();
            assertThat(store.open(u.key())).isEmpty();
        } finally { finish.countDown(); }
    }

    @Test void expiredCleanupCannotRemoveAnUploadClaimedByRegistration() throws Exception {
        var u=completed();db.update("UPDATE rnw_material_upload SET updated_at=now()-interval '25 hours' WHERE token=?",u.token());
        var registered=new CountDownLatch(1);var finish=new CountDownLatch(1);
        Future<?> registration=pool.submit(()->asCorp(()->tx().execute(status->{register(u);registered.countDown();await(finish);return null;})));
        try {
            await(registered);
            Future<?> anotherUpload=pool.submit(()->uploads.start(CORP,"next.pdf",30));
            awaitUploadRowLock();finish.countDown();registration.get(15,TimeUnit.SECONDS);anotherUpload.get(15,TimeUnit.SECONDS);
            assertThat(db.queryForObject("SELECT status FROM rnw_material_upload WHERE token=?",String.class,u.token())).isEqualTo("USED");
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_file WHERE storage_path=?",Integer.class,u.key())).isEqualTo(1);
            assertOriginal(u);
        } finally { finish.countDown(); }
    }

    @Test void registrationRollbackKeepsTheUploadReusableAndOriginalIntact() throws Exception {
        var u=completed();tx().executeWithoutResult(status->{register(u);status.setRollbackOnly();});
        assertThat(db.queryForObject("SELECT status FROM rnw_material_upload WHERE token=?",String.class,u.token())).isEqualTo("COMPLETED");
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_material",Integer.class)).isZero();
        assertOriginal(u);assertThat(register(u).files()).hasSize(1);assertOriginal(u);
    }

    @Test void cancellationRollbackKeepsItsRowAndOriginal() throws Exception {
        var u=completed();tx().executeWithoutResult(status->{
            try { uploads.cancel(CORP,u.token()); }catch(Exception e){throw new RuntimeException(e);}
            status.setRollbackOnly();
        });
        assertThat(db.queryForObject("SELECT status FROM rnw_material_upload WHERE token=?",String.class,u.token())).isEqualTo("COMPLETED");
        assertOriginal(u);
    }

    @Test void usedTokenAndOtherCompanyCannotDeleteTheOriginal() throws Exception {
        var u=completed();
        assertThatThrownBy(()->uploads.cancel(OTHER,u.token())).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertOriginal(u);register(u);
        assertThat(cancelStatus(u.token())).isEqualTo(HttpStatus.CONFLICT);assertOriginal(u);
    }

    @Test void normalUnregisteredCancellationStillRemovesCompletedAndReceivingFiles() throws Exception {
        var u=completed();assertThat(cancelStatus(u.token())).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(store.open(u.key())).isEmpty();
        UUID receiving=UUID.fromString(uploads.start(CORP,"partial.pdf",30).token());
        uploads.chunk(CORP,receiving,0,new ByteArrayInputStream(new byte[30]));
        Path temp=Path.of(db.queryForObject("SELECT temp_path FROM rnw_material_upload WHERE token=?",String.class,receiving));
        assertThat(Files.exists(temp)).isTrue();assertThat(cancelStatus(receiving)).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(Files.exists(temp)).isFalse();
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_upload",Integer.class)).isZero();
    }

    @Test void expiredUnusedOriginalIsRemovedOnlyAfterTheOuterTransactionCommits() throws Exception {
        var u=completed();db.update("UPDATE rnw_material_upload SET updated_at=now()-interval '25 hours' WHERE token=?",u.token());
        tx().executeWithoutResult(status->{
            try { uploads.start(CORP,"next.pdf",30);assertOriginal(u); }catch(Exception e){throw new RuntimeException(e);}
        });
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_upload WHERE token=?",Integer.class,u.token())).isZero();
        assertThat(store.open(u.key())).isEmpty();
    }
}
