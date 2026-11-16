package kr.terre.renewal.material;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import kr.terre.domain.evidence.application.MaterialAccessService;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.renewal.docai.*;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

/** Real migrations, SQL, local AttachmentStore and native upload policy. Synthetic bytes only; no model calls. */
@Tag("integration") @SpringBootTest @DirtiesContext @TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RenewalMaterialIntegrationTest {
    static final String SCHEMA="renewal_material_"+UUID.randomUUID().toString().replace("-","");
    static final Actor CORP=new Actor(1000,"CORP",100L,"PRO","materials@example.invalid","검증 담당",false);
    static final Actor OTHER=new Actor(1001,"CORP",200L,"PRO","other@example.invalid","다른 기업",false);
    @Autowired JdbcTemplate db;
    @Autowired MaterialUploadService uploads;
    @Autowired MaterialService materials;
    @Autowired MaterialRepository repo;
    @Autowired LegacyMaterialBridge legacy;
    @Autowired AttachmentStore store;
    @Autowired MaterialAccessService nativePolicy;
    @Autowired DocAnalysisService analyses;
    @Autowired DocAnalysisRepository jobs;
    @Autowired DocOcrService ocrService;
    @Autowired kr.terre.renewal.report.EvidenceInputService evidenceInputs;
    @Autowired kr.terre.renewal.RenewalProperties properties;
    @Autowired ObjectMapper json;
    @MockitoBean TokenStore tokens;
    @MockitoBean DocScreeningClient screening;
    @MockitoBean DocAnalysisWorker worker;

    @DynamicPropertySource static void isolated(DynamicPropertyRegistry p){
        String url=System.getenv("RENEWAL_AUX_JDBC_URL");
        if(url==null)url=System.getenv("SPRING_DATASOURCE_URL");
        if(url==null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_(?:renewal|tiles)_test(?:\\?.*)?"))
            throw new IllegalStateException("A dedicated local/CI terre renewal or tiles test database is required");
        final String testUrl=url;
        p.add("spring.datasource.url",()->testUrl+(testUrl.contains("?")?"&":"?")+"currentSchema="+SCHEMA+",public");
        p.add("spring.flyway.schemas",()->SCHEMA);p.add("spring.flyway.default-schema",()->SCHEMA);
        p.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
        p.add("terre.company-dir",()->Path.of("build",SCHEMA,"empty-company").toAbsolutePath().toString());
        p.add("terre.company-mapping-file",()->"");p.add("terre.admin-password",()->"");
        p.add("terre.upload-dir",()->Path.of("build",SCHEMA,"uploads").toAbsolutePath().toString());
        p.add("terre.storage.kind",()->"local");p.add("renewal.enabled",()->true);p.add("DOC_ANALYSIS_ENABLED",()->true);
    }
    @BeforeEach void fixtures(){
        assertThat(db.queryForObject("SELECT current_schema()",String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member,industry,indicator CASCADE");
        db.update("INSERT INTO organization(id,name,contract_status,plan) VALUES(100,'자료 검증 기업','ACTIVE','PRO'),(200,'다른 기업','ACTIVE','PRO')");
        db.update("INSERT INTO member(id,email,password_hash,name,role,status,org_id) VALUES(1000,'materials@example.invalid','unused','검증 담당','CORP','ACTIVE',100),(1001,'other@example.invalid','unused','다른 기업','CORP','ACTIVE',200)");
        db.update("INSERT INTO site(id,org_id,name,geom) VALUES(1,100,'검증 사업장',ST_SetSRID(ST_MakePoint(127,35),4326)),(2,200,'다른 사업장',ST_SetSRID(ST_MakePoint(128,35),4326))");
        db.update("INSERT INTO indicator(id,framework_code,code,name,evidence_rule,sort,active,site_scoped,input_type) VALUES(9101,'TNFD','TEST-MATERIAL','자료 입력','corp',990,true,true,'text')");
        db.update("INSERT INTO app_setting(key,value) VALUES('plan.paywall_enabled','false') ON CONFLICT(key) DO UPDATE SET value='false'");
        SecurityContextHolder.getContext().setAuthentication(new ActorAuthenticationToken(
            Jwt.withTokenValue("isolated-synthetic").header("alg","none").subject("1000").build(),
            List.of(new SimpleGrantedAuthority("ROLE_CORP")),CORP.toNative()));
        reset(screening);when(screening.relative(anyString())).thenAnswer(i->i.getArgument(0));
    }
    @AfterEach void authClear(){SecurityContextHolder.clearContext();}
    @AfterAll void cleanup(){db.execute("DROP SCHEMA "+SCHEMA+" CASCADE");}
    byte[] pdf(String text)throws Exception{
        var bytes=new ByteArrayOutputStream();var doc=new com.lowagie.text.Document();
        com.lowagie.text.pdf.PdfWriter.getInstance(doc,bytes);doc.open();doc.add(new com.lowagie.text.Paragraph(text));doc.close();return bytes.toByteArray();
    }
    MaterialViews.FileRef upload(String name,byte[] bytes)throws Exception{
        var start=uploads.start(CORP,name,bytes.length);UUID token=UUID.fromString(start.token());
        uploads.chunk(CORP,token,0,new ByteArrayInputStream(bytes));uploads.complete(CORP,token);
        return new MaterialViews.FileRef(token.toString(),"ORIGINAL");
    }
    MaterialViews.MaterialDetail document(String title)throws Exception{
        return materials.create(CORP,1,new MaterialViews.MaterialRequest("DOCUMENT",null,null,null,null,
            List.of(upload(title+".pdf",pdf(title))),List.of(),title)).material();
    }
    @Test void actualChunksStorageAndUnusedDeletionReleaseQuota()throws Exception{
        byte[] bytes=pdf("synthetic source");var ref=upload("source.pdf",bytes);
        var d=materials.create(CORP,1,new MaterialViews.MaterialRequest("DOCUMENT",null,null,null,null,List.of(ref),List.of(),"보관 문서")).material();
        var file=materials.file(CORP,d.files().get(0).id());
        try(var local=store.open(file.storagePath()).orElseThrow()){assertThat(Files.readAllBytes(local.path())).isEqualTo(bytes);}
        assertThatThrownBy(()->materials.detail(OTHER,d.summary().id(),null)).isInstanceOf(RuntimeException.class);
        assertThat(db.queryForObject("SELECT count(*) FROM upload",Integer.class)).isZero();
        var paths=materials.deleteDocument(CORP,d.summary().id());materials.removeStoredFiles(paths);
        assertThat(store.open(file.storagePath())).isEmpty();
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_upload",Integer.class)).isZero();
    }
    @Test void projectedNativeSourceIsStableAndHistoricalBytesSurviveLibraryDelete()throws Exception{
        var d=document("역사 보존");long fileId=d.files().get(0).id();var original=materials.file(CORP,fileId);
        assertThat(d.files().get(0).uploadId()).isNull();
        var linked=materials.evidenceFile(CORP,fileId);assertThat(materials.evidenceFile(CORP,fileId).uploadId()).isEqualTo(linked.uploadId());
        assertThat(materials.detail(CORP,d.summary().id(),null).files().get(0).uploadId()).isEqualTo(linked.uploadId());
        assertThat(db.queryForObject("SELECT storage_path FROM upload WHERE id=?",String.class,linked.uploadId())).isEqualTo(original.storagePath());
        nativePolicy.checkUploadRead(CORP.toNative(),linked.uploadId());
        assertThatThrownBy(()->nativePolicy.checkUploadRead(OTHER.toNative(),linked.uploadId())).isInstanceOf(RuntimeException.class);
        db.update("INSERT INTO rnw_evidence_source(org_id,indicator_id,site_key,material_file_id,upload_id,page_ref) VALUES(100,9101,1,?,?,?)",fileId,linked.uploadId(),"1쪽");
        db.update("INSERT INTO evidence(org_id,indicator_id,site_id,upload_id,source_kind) VALUES(100,9101,1,?,'MANUAL')",linked.uploadId());
        assertThatThrownBy(()->materials.deleteDocument(CORP,d.summary().id())).isInstanceOf(RuntimeException.class);
        db.update("DELETE FROM rnw_evidence_source");
        db.update("DELETE FROM evidence");
        var freed=materials.deleteDocument(CORP,d.summary().id());materials.removeStoredFiles(freed);
        assertThat(freed).isEmpty();assertThat(db.queryForObject("SELECT count(*) FROM upload WHERE id=?",Integer.class,linked.uploadId())).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_upload",Integer.class)).isZero();
        try(var local=store.open(original.storagePath()).orElseThrow()){assertThat(Files.size(local.path())).isPositive();}
        assertThatThrownBy(()->nativePolicy.checkUploadRead(new kr.terre.global.security.actor.Actor(1002,kr.terre.global.security.actor.MemberRole.CONSULTANT,null),linked.uploadId())).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->nativePolicy.checkAnalysis(CORP.toNative(),linked.uploadId())).isInstanceOf(RuntimeException.class);
    }
    @Test void selectedSecondPdfAndArchiveStopRealPersistedOcrLeases()throws Exception{
        var d=materials.create(CORP,1,new MaterialViews.MaterialRequest("POST_EIA",2025,1,"전체 사업지구",null,
            List.of(upload("first.pdf",pdf("first")),upload("second.pdf",pdf("second"))),List.of())).material();
        long second=d.files().stream().filter(f->f.fileName().equals("second.pdf")).findFirst().orElseThrow().id();
        var f=materials.file(CORP,second);
        when(screening.inspect(eq(f.storagePath()),eq(f.sha256()))).thenReturn(json.readTree("{\"pageCount\":2,\"pages\":[{\"kind\":\"TEXT\"},{\"kind\":\"SCAN\"}]}"));
        assertThat(analyses.pagesInfo(CORP,d.summary().id(),second).pageCount()).isEqualTo(2);
        var request=new DocAnalysisService.RequestBody("TNFD",List.of(9101L),second);
        var run=analyses.request(CORP,d.summary().id(),request).brief();
        assertThat(run.fileId()).isEqualTo(second);assertThat(analyses.request(CORP,d.summary().id(),request).brief().id()).isEqualTo(run.id());
        UUID lease=UUID.randomUUID();assertThat(jobs.claim(lease,900)).contains(run.id());
        assertThat(jobs.saveInspection(run.id(),lease,1,0,1,List.of(new DocAnalysisRepository.Page(1,"SCAN",0,1,"WAIT","NONE",null)),List.of(new int[]{0,1,1}))).isTrue();
        jobs.enqueueOcr(run.id(),1);var ocr=jobs.claimOcr(UUID.randomUUID(),600,false).orElseThrow();
        assertThat(jobs.ocrSource(ocr.id(),ocr.lease())).contains(new kr.terre.renewal.docai.DocAnalysisRepository.OcrSource(f.storagePath(), f.mime()));
        assertThat(jobs.ocrSource(ocr.id(),UUID.randomUUID())).isEmpty();
        materials.archive(CORP,d.summary().id());
        assertThat(jobs.ocrSource(ocr.id(),ocr.lease())).isEmpty();
        assertThat(jobs.completeOcr(ocr.id(),ocr.lease(),true,"[]",null,1)).isEmpty();
        assertThat(jobs.claimOcr(UUID.randomUUID(),600,false)).isEmpty();
        verify(screening).inspect(f.storagePath(),f.sha256());verify(screening,never()).unit(anyMap());
    }
    private byte[] image(String format) throws IOException {
        var pixels = new java.awt.image.BufferedImage(120, 80, java.awt.image.BufferedImage.TYPE_INT_RGB);
        try (var out = new ByteArrayOutputStream()) {
            assertThat(javax.imageio.ImageIO.write(pixels, format, out)).isTrue();
            return out.toByteArray();
        }
    }

    private MaterialViews.MaterialDetail imageDocument(String filename, byte[] bytes) throws Exception {
        return materials.create(CORP, 1, new MaterialViews.MaterialRequest("DOCUMENT", null, null, null, null,
                List.of(upload(filename, bytes)), List.of(), filename)).material();
    }

    @Test void imageEvidenceUsesOriginalNativeUploadAndRetainsDocumentPageAttribution() throws Exception {
        db.update("INSERT INTO org_framework(org_id,framework_code) VALUES(100,'TNFD') ON CONFLICT DO NOTHING");
        byte[] original = image("PNG");
        var d = imageDocument("evidence.png", original);
        long fileId = d.files().get(0).id();
        evidenceInputs.saveCorpInput(CORP, 9101,
                new kr.terre.renewal.report.dto.CorpInputRequest("확인하고 적용한 이미지 근거", null, false, null, null, fileId, "1쪽"),
                null, 1L);
        var saved = db.queryForMap("""
                SELECT e.value_text,e.upload_id,s.material_file_id,s.page_ref,u.mime
                FROM evidence e JOIN rnw_evidence_source s ON s.indicator_id=e.indicator_id AND s.org_id=e.org_id
                JOIN upload u ON u.id=e.upload_id WHERE e.indicator_id=9101
                """);
        assertThat(saved).containsEntry("value_text", "확인하고 적용한 이미지 근거")
                .containsEntry("material_file_id", fileId).containsEntry("page_ref", "1쪽").containsEntry("mime", "image/png");
        var stored = materials.file(CORP, fileId);
        try (var local = store.open(stored.storagePath()).orElseThrow()) {
            assertThat(Files.readAllBytes(local.path())).isEqualTo(original);
        }
        assertThatThrownBy(() -> evidenceInputs.saveCorpInput(OTHER, 9101,
                new kr.terre.renewal.report.dto.CorpInputRequest("다른 기업의 요청", null, false, null, null, fileId, "1쪽"), null, 2L))
                .isInstanceOf(RuntimeException.class);
        assertThat(db.queryForObject("SELECT value_text FROM evidence WHERE indicator_id=9101", String.class)).isEqualTo("확인하고 적용한 이미지 근거");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"jpg", "JPEG", "png"})
    void imageUploadKeepsOriginalAndShowsStoredOcrTextAndLocation(String extension) throws Exception {
        boolean png = extension.equals("png");
        String mime = png ? "image/png" : "image/jpeg";
        byte[] pixels = image(png ? "png" : "jpeg");
        var document = imageDocument("현장 보고." + extension, pixels);
        long materialId = document.summary().id();
        long fileId = document.files().get(0).id();
        var file = materials.file(CORP, fileId);
        assertThat(file.mime()).isEqualTo(mime);
        assertThat(analyses.sources(CORP, 1L, false)).isEmpty();
        assertThat(analyses.sources(CORP, 1L, true)).extracting(DocAnalysisService.SourceView::mime).containsExactly(mime);
        var request = new DocAnalysisService.RequestBody(null, null, fileId);
        var queued = analyses.request(CORP, materialId, request);
        long runId = queued.brief().id();
        assertThat(queued.brief().status()).isEqualTo("QUEUED");
        assertThat(queued.brief().ocrPending()).isEqualTo(1);
        assertThat(analyses.request(CORP, materialId, request).brief().id()).isEqualTo(runId);
        assertThat(jobs.claim(UUID.randomUUID(), 600)).isEmpty();
        assertThatThrownBy(() -> analyses.request(OTHER, materialId, request)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> analyses.detail(OTHER, runId)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> analyses.page(OTHER, runId, 1)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> materials.file(OTHER, fileId)).isInstanceOf(ApiException.class);

        assertThat(ocrService.claim(false)).isEmpty();
        var job = ocrService.claim(true).orElseThrow();
        assertThat(job.mime()).isEqualTo(mime);
        assertThat(analyses.detail(CORP, runId).brief().status()).isEqualTo("RUNNING");
        var source = ocrService.sourceRef(job.id(), job.lease());
        assertThat(ocrService.sourceType(source).toString()).isEqualTo(mime);
        try (var local = ocrService.source(source)) {
            assertThat(Files.readAllBytes(local.path())).isEqualTo(pixels);
        }
        var blocks = json.readTree("""
                [{"text":"방류수 8.1 mg/L","region":[0.1,0.2,0.8,0.3],"confidence":0.98}]
                """);
        var malformed = json.readTree("[null]");
        assertThatThrownBy(() -> ocrService.complete(job.id(),
                new DocOcrService.Result(job.lease(), true, malformed, null, 10)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus().value()).isEqualTo(400));
        assertThat(analyses.detail(CORP, runId).brief().status()).isEqualTo("RUNNING");
        ocrService.complete(job.id(), new DocOcrService.Result(job.lease(), true, blocks, null, 10));
        var result = analyses.detail(CORP, runId);
        assertThat(result.brief().status()).isEqualTo("SUCCEEDED");
        assertThat(result.brief().fileId()).isEqualTo(fileId);
        assertThat(result.imageBlocks()).isEqualTo(blocks);
        assertThat(result.candidates()).isEmpty();
        assertThat(db.queryForObject("SELECT count(*) FROM evidence", Integer.class)).isZero();

        when(screening.render(file.storagePath(), file.sha256(), 1, 1600, mime)).thenReturn(pixels);
        assertThat(analyses.page(CORP, runId, 1)).isEqualTo(pixels);
        assertThatThrownBy(() -> analyses.page(CORP, runId, 2)).isInstanceOf(ApiException.class);
        verify(screening, never()).inspect(anyString(), anyString());
        verify(screening, never()).unit(anyMap());
    }

    @Test void emptyImageOcrCanBeDistinguishedFromFailureAndRetried() throws Exception {
        var doc = imageDocument("빈 이미지.png", image("png"));
        long materialId = doc.summary().id();
        var request = new DocAnalysisService.RequestBody(null, null, null);
        long runId = analyses.request(CORP, materialId, request).brief().id();
        when(screening.ocr(anyString(), anyString(), eq(1), eq("image/png")))
                .thenThrow(new DocScreeningClient.ScreeningFailure(503, "OCR_UNAVAILABLE"))
                .thenReturn(json.readTree("{\"blocks\":[]}"));
        ocrService.runNext();
        var failed = analyses.detail(CORP, runId);
        assertThat(failed.brief().status()).isEqualTo("FAILED");
        assertThat(failed.brief().errorCode()).isEqualTo("OCR_UNAVAILABLE");
        assertThat(failed.brief().ocrPending()).isZero();
        assertThat(analyses.retry(CORP, runId).brief().status()).isEqualTo("QUEUED");
        ocrService.runNext();
        var empty = analyses.detail(CORP, runId);
        assertThat(empty.brief().status()).isEqualTo("NO_EVIDENCE");
        assertThat(empty.brief().errorCode()).isNull();
        assertThat(empty.imageBlocks().isEmpty()).isTrue();
        assertThat(empty.attempts()).isEqualTo(2);
    }

    @Test void expiredAndArchivedImageJobsCannotPublishText() throws Exception {
        var doc = imageDocument("임대 검증.png", image("png"));
        long materialId = doc.summary().id();
        var request = new DocAnalysisService.RequestBody(null, null, null);
        long runId = analyses.request(CORP, materialId, request).brief().id();
        var expired = jobs.claimOcr(UUID.randomUUID(), 600, true).orElseThrow();
        db.update("UPDATE rnw_doc_ocr_job SET attempts=3, lease_until=now()-interval '1 minute' WHERE id=?", expired.id());
        assertThat(jobs.ocrSource(expired.id(), expired.lease())).isEmpty();
        assertThat(jobs.completeOcr(expired.id(), expired.lease(), true, "[]", null, 10)).isEmpty();
        assertThat(jobs.expireOcrLeases()).isEqualTo(1);
        assertThat(analyses.detail(CORP, runId).brief().errorCode()).isEqualTo("OCR_LEASE_EXPIRED");

        analyses.retry(CORP, runId);
        var archived = jobs.claimOcr(UUID.randomUUID(), 600, true).orElseThrow();
        materials.archive(CORP, materialId);
        assertThat(jobs.ocrSource(archived.id(), archived.lease())).isEmpty();
        assertThat(jobs.completeOcr(archived.id(), archived.lease(), true, "[]", null, 10)).isEmpty();
        assertThatThrownBy(() -> analyses.detail(CORP, runId)).isInstanceOf(ApiException.class);
    }

    @Test void imageEvidenceOcrRejectsExpiredReplacedAndArchivedLeaseCallbacks() throws Exception {
        var doc = imageDocument("새 이미지 근거.png", image("png"));
        long materialId = doc.summary().id();
        var requested = analyses.request(CORP, materialId, new DocAnalysisService.RequestBody("TNFD", List.of(9101L), null));
        long runId = requested.brief().id();
        UUID runLease = UUID.randomUUID(); assertThat(jobs.claim(runLease, 900)).contains(runId);
        assertThat(jobs.saveInspection(runId, runLease, 1, 0, 1,
                List.of(new DocAnalysisRepository.Page(1,"SCAN",0,1,"WAIT","NONE",null)),List.of(new int[]{0,1,1}))).isTrue();
        jobs.enqueueOcr(runId, 1); jobs.release(runId, runLease);
        var expired = jobs.claimOcr(UUID.randomUUID(), 600, true).orElseThrow();
        db.update("UPDATE rnw_doc_ocr_job SET lease_until=now()-interval '1 minute' WHERE id=?", expired.id());
        var before = db.queryForMap("SELECT status,blocks,lease_token FROM rnw_doc_ocr_job WHERE id=?", expired.id());
        assertThat(jobs.completeOcr(expired.id(), expired.lease(), true, "[]", null, 10)).isEmpty();
        assertThat(db.queryForMap("SELECT status,blocks,lease_token FROM rnw_doc_ocr_job WHERE id=?", expired.id())).isEqualTo(before);
        assertThatThrownBy(() -> ocrService.complete(expired.id(), new DocOcrService.Result(expired.lease().toString(), true, json.readTree("[]"), null, 10)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus().value()).isEqualTo(409));
        var current = jobs.claimOcr(UUID.randomUUID(), 600, true).orElseThrow();
        assertThat(current.id()).isEqualTo(expired.id());
        assertThat(current.lease()).isNotEqualTo(expired.lease());
        assertThat(jobs.completeOcr(expired.id(), expired.lease(), true, "[]", null, 10)).isEmpty();
        assertThat(jobs.ocrBlocks(runId, 1)).isEmpty();
        materials.archive(CORP, materialId);
        assertThat(jobs.completeOcr(current.id(), current.lease(), true, "[]", null, 10)).isEmpty();
        assertThat(jobs.ocrBlocks(runId, 1)).isEmpty();
        assertThat(jobs.run(runId).orElseThrow().errorCode()).isEqualTo("MATERIAL_HIDDEN");
        assertThat(jobs.claimOcr(UUID.randomUUID(), 600, true)).isEmpty();
    }

    @Test void imageUploadRejectsRenamedTruncatedAndOversizedSources() throws Exception {
        byte[] jpeg = image("jpeg");
        byte[] png = image("png");
        byte[] corruptPng = png.clone();
        corruptPng[corruptPng.length - 1] ^= 1;
        assertThatThrownBy(() -> upload("different.png", jpeg)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> upload("broken.jpg", Arrays.copyOf(jpeg, jpeg.length - 2))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> upload("broken.png", corruptPng)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> upload("truncated-idat.png", editPng(png, true)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("MATERIAL_FILE_MISMATCH"));
        assertThatThrownBy(() -> upload("invalid-profile.png", editPng(png, false)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("MATERIAL_FILE_MISMATCH"));
        assertThatThrownBy(() -> uploads.start(CORP, "large.png", 30L * 1024 * 1024 + 1))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("MATERIAL_FILE_TOO_LARGE"));
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_material_upload", Integer.class)).isZero();
    }

    private byte[] editPng(byte[] png, boolean shortenIdat) throws IOException {
        var buffer = java.nio.ByteBuffer.wrap(png);
        var bytes = new ByteArrayOutputStream();
        bytes.write(png, 0, 8);
        buffer.position(8);
        try (var out = new DataOutputStream(bytes)) {
            while (buffer.hasRemaining()) {
                byte[] data = new byte[buffer.getInt()];
                byte[] type = new byte[4];
                buffer.get(type).get(data).getInt();
                String name = new String(type, java.nio.charset.StandardCharsets.US_ASCII);
                if (shortenIdat && name.equals("IDAT")) data = Arrays.copyOf(data, data.length - 4);
                writePngChunk(out, name, data);
                if (!shortenIdat && name.equals("IHDR")) {
                    writePngChunk(out, "iCCP", new byte[]{'p', 0, 1, 1});
                }
            }
        }
        return bytes.toByteArray();
    }

    private void writePngChunk(DataOutputStream out, String name, byte[] data) throws IOException {
        byte[] type = name.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        var crc = new java.util.zip.CRC32();
        crc.update(type);
        crc.update(data);
        out.writeInt(data.length);
        out.write(type);
        out.write(data);
        out.writeInt((int) crc.getValue());
    }

    @Test void acceptedImageChunkCannotBeOverwrittenByAReplay() throws Exception {
        byte[] png = image("png");
        var upload = uploads.start(CORP, "original.png", png.length);
        UUID token = UUID.fromString(upload.token());
        var progress = uploads.chunk(CORP, token, 0, new ByteArrayInputStream(png));
        assertThat(uploads.chunk(CORP, token, 0, new ByteArrayInputStream(new byte[png.length]))).isEqualTo(progress);
        uploads.complete(CORP, token);
        var material = materials.create(CORP, 1, new MaterialViews.MaterialRequest("DOCUMENT", null, null, null, null,
                List.of(new MaterialViews.FileRef(upload.token(), "ORIGINAL")), List.of(), "검증 이미지")).material();
        var file = materials.file(CORP, material.files().get(0).id());
        try (var copy = store.open(file.storagePath()).orElseThrow()) {
            assertThat(Files.readAllBytes(copy.path())).isEqualTo(png);
        }
    }

    @Test void existingNativeMaterialAndManualRowsImportOnceWithoutChangingNativeRows()throws Exception{
        byte[] bytes=pdf("legacy real path");AttachmentStore.Stored stored=store.save(100,"pdf",new ByteArrayInputStream(bytes));
        String sha;try(var local=store.open(stored.storagePath()).orElseThrow()){sha=store.fingerprint(local.path());}
        db.update("INSERT INTO upload(id,org_id,file_name,mime,size_bytes,storage_path,uploaded_by,sha256,uploaded_at) VALUES(77,100,'기존조사.pdf','application/pdf',?,?,1000,?,now())",bytes.length,stored.storagePath(),sha);
        db.update("INSERT INTO site_material(id,org_id,site_id,upload_id,type,report_year,survey_year_label,report_scope,page_count,revision,created_by,updated_by) VALUES(88,100,1,77,'POST_SURVEY',2024,'2차년도','기존 조사 범위',1,1,1000,1000)");
        db.update("INSERT INTO survey_summary(material_id,ordinal,item,period,baseline_year,baseline_value,current_value,unit,compliance,measures,method,source_page) VALUES(88,1,'BOD','2024년',2020,'1.0','2.0','mg/L','기준 만족','유지','분석법',1)");
        var list=materials.listSite(CORP,1);assertThat(materials.listSite(CORP,1)).hasSize(1);
        var imported=materials.detail(CORP,list.get(0).id(),null);
        assertThat(imported.surveyRows()).hasSize(1);assertThat(imported.surveyRows().get(0).currentValue()).isEqualTo("2.0");
        assertThat(imported.files().get(0).fileName()).isEqualTo("기존조사.pdf");
        assertThat(imported.files().get(0).uploadId()).isEqualTo(77);
        assertThat(db.queryForObject("SELECT survey_year_label FROM site_material WHERE id=88",String.class)).isEqualTo("2차년도");
        assertThat(db.queryForObject("SELECT current_value FROM survey_summary WHERE material_id=88",String.class)).isEqualTo("2.0");
        assertThat(legacy.uploads(CORP).get(0).id()).isEqualTo(77);
    }
    @Test void legacyRowsAtOldWidthsAndBlankUploadMetaImportWithoutLossOrFailure()throws Exception{
        byte[] bytes=pdf("legacy wide rows");AttachmentStore.Stored stored=store.save(100,"pdf",new ByteArrayInputStream(bytes));
        // V8 upload 는 형식 · 크기 · 지문이 비어 있을 수 있다
        db.update("INSERT INTO upload(id,org_id,file_name,mime,size_bytes,storage_path,uploaded_by,sha256,uploaded_at) VALUES(78,100,'넓은조사.pdf',NULL,NULL,?,1000,NULL,now())",stored.storagePath());
        String scope="범".repeat(3000);
        db.update("INSERT INTO site_material(id,org_id,site_id,upload_id,type,report_year,survey_year_label,report_scope,page_count,revision,created_by,updated_by) VALUES(89,100,1,78,'POST_SURVEY',2024,'3차년도',?,1,1,1000,1000)",scope);
        // V28 survey_summary 각 칸의 최대 폭
        String item="항".repeat(300),period="기".repeat(300),base="1".repeat(2000),now="2".repeat(2000),unit="u".repeat(100),comp="준".repeat(2000),measures="조".repeat(10000),method="법".repeat(3000);
        db.update("INSERT INTO survey_summary(material_id,ordinal,item,period,baseline_year,baseline_value,current_value,unit,compliance,measures,method,source_page) VALUES(89,1,?,?,2020,?,?,?,?,?,?,1)",item,period,base,now,unit,comp,measures,method);
        var list=materials.listSite(CORP,1);assertThat(list).hasSize(1);
        var imported=materials.detail(CORP,list.get(0).id(),null);
        var row=imported.surveyRows().get(0);
        assertThat(row.item()).isEqualTo(item);assertThat(row.period()).isEqualTo(period);
        assertThat(row.baselineValue()).isEqualTo(base);assertThat(row.currentValue()).isEqualTo(now);
        assertThat(row.unit()).isEqualTo(unit);assertThat(row.criterion()).isEqualTo(comp);
        assertThat(row.actionTaken()).isEqualTo(measures);assertThat(row.method()).isEqualTo(method);
        assertThat(imported.surveyScope()).isEqualTo(scope);
        var file=imported.files().get(0);
        assertThat(file.mime()).isEqualTo("application/pdf");assertThat(file.sizeBytes()).isEqualTo(bytes.length);
        // 원본 upload · 요약 행은 바꾸지 않는다
        assertThat(db.queryForObject("SELECT mime FROM upload WHERE id=78",String.class)).isNull();
        assertThat(db.queryForObject("SELECT size_bytes FROM upload WHERE id=78",Long.class)).isNull();
        assertThat(db.queryForObject("SELECT length(measures) FROM survey_summary WHERE material_id=89",Integer.class)).isEqualTo(10000);
    }
    @Test void workerPersistsInspectionUnitCandidatesAndCompletionWithoutExternalModel()throws Exception{
        var d=document("분석 작업");long fileId=d.files().get(0).id();var file=materials.file(CORP,fileId);
        when(screening.inspect(file.storagePath(),file.sha256())).thenReturn(json.readTree("{\"pageCount\":1,\"pages\":[{\"page\":1,\"kind\":\"TEXT\",\"chars\":200,\"images\":0}]}"));
        when(screening.unit(anyMap())).thenReturn(json.readTree("{\"status\":\"DONE\",\"facts\":{},\"candidates\":[{\"indicatorId\":9101,\"page\":1,\"quote\":\"Synthetic policy\",\"statementKind\":\"DOCUMENTED\",\"source\":\"TEXT\",\"checkState\":\"TEXT_MATCHED\"}],\"usage\":{\"calls\":2,\"inputTokens\":10,\"outputTokens\":5}}"));
        var run=analyses.request(CORP,d.summary().id(),new DocAnalysisService.RequestBody("TNFD",List.of(9101L),fileId)).brief();
        var actualWorker=new DocAnalysisWorker(jobs,screening,ocrService,properties,json);
        actualWorker.tick();actualWorker.tick();actualWorker.tick();
        var result=analyses.detail(CORP,run.id());
        assertThat(result.brief().status()).isEqualTo("SUCCEEDED");assertThat(result.brief().pagesDone()).isEqualTo(1);
        assertThat(result.candidates()).hasSize(1);assertThat(result.candidates().get(0).ordinal()).isZero();
        assertThat(result.usage().calls()).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(*) FROM evidence",Integer.class)).isZero();
        verify(screening,times(1)).unit(anyMap());
    }
}
