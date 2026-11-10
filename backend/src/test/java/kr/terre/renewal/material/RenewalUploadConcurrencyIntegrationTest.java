package kr.terre.renewal.material;

import static org.assertj.core.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.renewal.RenewalProperties;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.docai.DocAnalysisWorker;
import kr.terre.renewal.docai.DocScreeningClient;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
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
    @Autowired RenewalProperties properties;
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
        db.update("INSERT INTO site(id,org_id,name,geom) VALUES(1,100,'검증 사업장',ST_SetSRID(ST_MakePoint(127,35),4326)),(2,100,'다른 검증 사업장',ST_SetSRID(ST_MakePoint(128,35),4326))");
        pool=Executors.newFixedThreadPool(2);
        authenticate();
    }
    @AfterEach void release() throws Exception {
        SecurityContextHolder.clearContext();
        pool.shutdownNow();assertThat(pool.awaitTermination(25,TimeUnit.SECONDS)).isTrue();
    }
    @AfterAll void cleanup() { db.execute("DROP SCHEMA "+SCHEMA+" CASCADE"); }

    record Uploaded(UUID token,String key,byte[] bytes) {}
    record Receiving(UUID token,Path temp,byte[] bytes) {}
    Receiving receiving() throws Exception {
        var buffer=new ByteArrayOutputStream();var document=new com.lowagie.text.Document();
        com.lowagie.text.pdf.PdfWriter.getInstance(document,buffer);
        document.open();document.add(new com.lowagie.text.Paragraph("Synthetic upload concurrency source"));document.close();
        byte[] bytes=buffer.toByteArray();
        UUID token=UUID.fromString(uploads.start(CORP,"source.pdf",bytes.length).token());
        uploads.chunk(CORP,token,0,new ByteArrayInputStream(bytes));
        return new Receiving(token,Path.of(db.queryForObject("SELECT temp_path FROM rnw_material_upload WHERE token=?",String.class,token)),bytes);
    }
    Uploaded completed() throws Exception {
        var receiving=receiving();uploads.complete(CORP,receiving.token());
        return published(receiving);
    }
    Uploaded published(Receiving receiving) {
        return new Uploaded(receiving.token(),db.queryForObject("SELECT storage_path FROM rnw_material_upload WHERE token=?",String.class,receiving.token()),receiving.bytes());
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

    @FunctionalInterface interface SaveHook { void saved(AttachmentStore.Stored saved) throws IOException; }
    /** 실제 로컬 저장소를 사용하되 복사가 끝나고 아직 요청 스트림이 열린 지점을 제어한다. */
    class RecordingStore implements AttachmentStore {
        final List<Stored> copies=new CopyOnWriteArrayList<>();
        SaveHook hook=saved->{};
        boolean failSave;
        @Override public String fingerprint(Path path)throws IOException { return store.fingerprint(path); }
        @Override public Stored save(long orgId,String extension,InputStream content)throws IOException {
            if(failSave)throw new IOException("synthetic storage failure");
            Stored saved=store.save(orgId,extension,content);copies.add(saved);
            try { hook.saved(saved);return saved; }
            catch(IOException|RuntimeException|Error failure){store.delete(saved.storagePath());throw failure;}
        }
        @Override public void delete(String key){store.delete(key);}
        @Override public Optional<LocalCopy> open(String key){return store.open(key);}
    }
    MaterialUploadService completingWith(AttachmentStore storage) {
        return new MaterialUploadService(db,properties,storage,transactions,512,20);
    }
    void assertNoCopy(RecordingStore storage) {
        for(var copy:storage.copies)assertThat(store.open(copy.storagePath())).isEmpty();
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

    @Test void twoConcurrentCompletionsPublishOneCopyAndReturnTheSameResult() throws Exception {
        var receiving=receiving();var delayed=new RecordingStore();
        var copied=new CountDownLatch(1);var finish=new CountDownLatch(1);
        delayed.hook=saved->{copied.countDown();await(finish);};
        Future<MaterialUploadService.UploadDone> late=pool.submit(()->completingWith(delayed).complete(CORP,receiving.token()));
        try {
            await(copied);var winner=uploads.complete(CORP,receiving.token());var published=published(receiving);
            finish.countDown();assertThat(late.get(15,TimeUnit.SECONDS)).isEqualTo(winner);
            assertThat(uploads.complete(CORP,receiving.token())).isEqualTo(winner);
            assertThat(db.queryForObject("SELECT storage_path FROM rnw_material_upload WHERE token=?",String.class,receiving.token())).isEqualTo(published.key());
            assertThat(delayed.copies).hasSize(1);assertNoCopy(delayed);assertOriginal(published);
            assertThat(Files.exists(receiving.temp())).isFalse();
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_upload",Integer.class)).isEqualTo(1);
        } finally {finish.countDown();}
    }

    @Test void lateCompletionAfterRegistrationCannotReopenUsedTokenOrReplaceItsOriginal() throws Exception {
        var receiving=receiving();var delayed=new RecordingStore();
        var copied=new CountDownLatch(1);var finish=new CountDownLatch(1);
        delayed.hook=saved->{copied.countDown();await(finish);};
        Future<MaterialUploadService.UploadDone> late=pool.submit(()->completingWith(delayed).complete(CORP,receiving.token()));
        try {
            await(copied);var winner=uploads.complete(CORP,receiving.token());var published=published(receiving);
            register(published);finish.countDown();assertThat(late.get(15,TimeUnit.SECONDS)).isEqualTo(winner);
            assertThat(db.queryForObject("SELECT status FROM rnw_material_upload WHERE token=?",String.class,receiving.token())).isEqualTo("USED");
            assertThat(db.queryForObject("SELECT storage_path FROM rnw_material_upload WHERE token=?",String.class,receiving.token())).isEqualTo(published.key());
            assertThatThrownBy(()->materials.create(CORP,2,new MaterialViews.MaterialRequest("DOCUMENT",null,null,null,null,
                    List.of(new MaterialViews.FileRef(receiving.token().toString(),"ORIGINAL")),List.of(),"다른 문서")))
                    .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getCode()).isEqualTo("MATERIAL_UPLOAD_NOT_READY"));
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_file",Integer.class)).isEqualTo(1);
            assertNoCopy(delayed);assertOriginal(published);assertThat(Files.exists(receiving.temp())).isFalse();
        } finally {finish.countDown();}
    }

    @Test void staleReceivingReadAfterWinnerDeletedTempStillReturnsItsPublishedMetadata() throws Exception {
        var receiving=receiving();var read=new CountDownLatch(1);var finish=new CountDownLatch(1);var paused=new AtomicBoolean();
        var pausedDb=new JdbcTemplate(db.getDataSource()) {
            @Override public <T> List<T> query(String sql,RowMapper<T> mapper,Object... args) {
                var rows=super.query(sql,mapper,args);
                if(sql.contains("SELECT token, org_id") && paused.compareAndSet(false,true)){read.countDown();await(finish);}
                return rows;
            }
        };
        var slow=new MaterialUploadService(pausedDb,properties,store,transactions,512,20);
        Future<MaterialUploadService.UploadDone> late=pool.submit(()->slow.complete(CORP,receiving.token()));
        try {
            await(read);var winner=uploads.complete(CORP,receiving.token());var published=published(receiving);register(published);
            assertThat(Files.exists(receiving.temp())).isFalse();finish.countDown();
            assertThat(late.get(15,TimeUnit.SECONDS)).isEqualTo(winner);assertOriginal(published);
            assertThat(db.queryForObject("SELECT status FROM rnw_material_upload WHERE token=?",String.class,receiving.token())).isEqualTo("USED");
        } finally {finish.countDown();}
    }

    @Test void cancellationDuringCopyRejectsLateCompletionAndRemovesOnlyItsUnpublishedCopy() throws Exception {
        var receiving=receiving();var delayed=new RecordingStore();var copied=new CountDownLatch(1);var finish=new CountDownLatch(1);
        delayed.hook=saved->{copied.countDown();await(finish);};
        Future<?> late=pool.submit(()->completingWith(delayed).complete(CORP,receiving.token()));
        try {
            await(copied);assertThat(cancelStatus(receiving.token())).isEqualTo(HttpStatus.NO_CONTENT);finish.countDown();
            assertThatThrownBy(()->late.get(15,TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class)
                    .satisfies(e->assertThat(((ApiException)e.getCause()).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
            assertNoCopy(delayed);assertThat(Files.exists(receiving.temp())).isFalse();
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_upload",Integer.class)).isZero();
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_file",Integer.class)).isZero();
        } finally {finish.countDown();}
    }

    @Test void expiryDuringCopyCannotBeUndoneByLateCompletion() throws Exception {
        var receiving=receiving();var delayed=new RecordingStore();var copied=new CountDownLatch(1);var finish=new CountDownLatch(1);
        delayed.hook=saved->{copied.countDown();await(finish);};
        Future<?> late=pool.submit(()->completingWith(delayed).complete(CORP,receiving.token()));
        try {
            await(copied);db.update("UPDATE rnw_material_upload SET updated_at=now()-interval '25 hours' WHERE token=?",receiving.token());
            uploads.start(CORP,"next.pdf",30);finish.countDown();
            assertThatThrownBy(()->late.get(15,TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_upload WHERE token=?",Integer.class,receiving.token())).isZero();
            assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_upload",Integer.class)).isEqualTo(1);
            assertNoCopy(delayed);assertThat(Files.exists(receiving.temp())).isFalse();
        } finally {finish.countDown();}
    }

    @Test void storageFailureKeepsReceivingSourceForRetry() throws Exception {
        var receiving=receiving();var broken=new RecordingStore();broken.failSave=true;
        assertThatThrownBy(()->completingWith(broken).complete(CORP,receiving.token())).isInstanceOf(IOException.class);
        assertThat(broken.copies).isEmpty();assertThat(Files.readAllBytes(receiving.temp())).isEqualTo(receiving.bytes());
        assertThat(db.queryForObject("SELECT status FROM rnw_material_upload WHERE token=?",String.class,receiving.token())).isEqualTo("RECEIVING");
        uploads.complete(CORP,receiving.token());assertOriginal(published(receiving));
    }

    @Test void databasePublicationFailureDeletesCreatedCopyButRetainsReceivingSource() throws Exception {
        var receiving=receiving();var recording=new RecordingStore();
        db.execute("CREATE FUNCTION upload_publication_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'synthetic publication failure'; END; $$");
        db.execute("CREATE TRIGGER upload_publication_failure BEFORE UPDATE OF status ON rnw_material_upload FOR EACH ROW WHEN(NEW.status='COMPLETED') EXECUTE FUNCTION upload_publication_failure()");
        try {
            assertThatThrownBy(()->completingWith(recording).complete(CORP,receiving.token())).isInstanceOf(RuntimeException.class);
            assertThat(recording.copies).hasSize(1);assertNoCopy(recording);
            assertThat(Files.readAllBytes(receiving.temp())).isEqualTo(receiving.bytes());
            assertThat(db.queryForObject("SELECT status FROM rnw_material_upload WHERE token=?",String.class,receiving.token())).isEqualTo("RECEIVING");
        } finally {
            db.execute("DROP TRIGGER upload_publication_failure ON rnw_material_upload");db.execute("DROP FUNCTION upload_publication_failure()");
        }
        uploads.complete(CORP,receiving.token());assertOriginal(published(receiving));
    }

    @Test void outerRollbackOfCompletionDeletesNewCopyAndKeepsOriginalTempForRetry() throws Exception {
        var receiving=receiving();var recording=new RecordingStore();
        tx().executeWithoutResult(status->{
            try {
                completingWith(recording).complete(CORP,receiving.token());
                assertThat(Files.readAllBytes(receiving.temp())).isEqualTo(receiving.bytes());
                status.setRollbackOnly();
            }catch(IOException failure){throw new RuntimeException(failure);}
        });
        assertThat(recording.copies).hasSize(1);assertNoCopy(recording);
        assertThat(db.queryForObject("SELECT status FROM rnw_material_upload WHERE token=?",String.class,receiving.token())).isEqualTo("RECEIVING");
        assertThat(Files.readAllBytes(receiving.temp())).isEqualTo(receiving.bytes());
        uploads.complete(CORP,receiving.token());assertOriginal(published(receiving));
    }

    @Test void invalidContentsStillRejectAndReleaseTheirUnregisteredUpload() throws Exception {
        UUID token=UUID.fromString(uploads.start(CORP,"invalid.pdf",30).token());
        uploads.chunk(CORP,token,0,new ByteArrayInputStream(new byte[30]));
        Path temp=Path.of(db.queryForObject("SELECT temp_path FROM rnw_material_upload WHERE token=?",String.class,token));
        assertThatThrownBy(()->uploads.complete(CORP,token)).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE));
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_upload",Integer.class)).isZero();assertThat(Files.exists(temp)).isFalse();
    }
}
