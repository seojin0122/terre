package kr.terre.domain.report.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.domain.report.application.ReportExportService;
import kr.terre.domain.report.application.ReportExportWorker;
import kr.terre.domain.report.infrastructure.export.ReportPdfWriter;
import kr.terre.domain.report.model.ReportExportStore;
import kr.terre.domain.report.model.ReportFileStorage;
import kr.terre.domain.report.model.ReportFormat;
import kr.terre.domain.report.model.ReportSnapshotSource;
import kr.terre.domain.report.model.ReportStatus;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 전용 PostGIS DB의 임시 스키마·임시 파일만 사용한다.
 * #59/#84의 수집기는 합성 스냅샷으로 대체하며 실제 공시 판정·대응률 연결을 검증했다고 주장하지 않는다.
 * 나머지 HTTP·권한·DB 커밋·작업 상태·XLSX/PDF 파일 보존 경로는 실제 구현을 사용한다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ReportExportIntegrationTest {
    private static final String SCHEMA = "report_export71_" + UUID.randomUUID().toString().replace("-", "");
    private static final String FRAMEWORK = "IT71";
    // Spring가 속성을 읽기 전에 존재해야 한다. JUnit의 @TempDir 주입 시점에는 아직 null이다.
    private static final Path filesRoot = temporaryDirectory();
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ReportExportService exports;
    @Autowired ReportExportWorker worker;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoBean ReportSnapshotSource source;
    @MockitoBean TokenStore tokens;
    @MockitoBean(name = "reportExportExecutor") Executor executor;
    @MockitoSpyBean ReportFileStorage files;
    @MockitoSpyBean ReportExportStore store;
    @MockitoSpyBean ReportPdfWriter pdf;
    private final Deque<Runnable> tasks = new ArrayDeque<>();
    private Map<String, Object> captured;

    @DynamicPropertySource
    static void isolated(DynamicPropertyRegistry properties) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://[^/]+/terre_tiles_test(?:\\?.*)?")) {
            throw new IllegalStateException("전용 terre_tiles_test DB를 명시해야 합니다.");
        }
        properties.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?")
                + "currentSchema=" + SCHEMA + ",public");
        properties.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", ""));
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        properties.add("terre.upload-dir", () -> filesRoot.resolve("uploads").toString());
        properties.add("terre.company-dir", () -> filesRoot.resolve("empty-company").toString());
        properties.add("terre.company-mapping-file", () -> "");
        properties.add("terre.admin-password", () -> "");
    }

    @BeforeEach
    void syntheticFixtures() {
        assertThat(db.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        assertThat(db.queryForObject("select current_database()", String.class)).isEqualTo("terre_tiles_test");
        // 위에서 확인한 이 시험의 임시 스키마 안에서만 합성 기업의 종속 자료를 정리한다.
        db.execute("truncate organization cascade");
        db.update("insert into organization(id,name,plan,contract_status) values "
                + "(1000,'합성 기업 A','FREE','ACTIVE'),(2000,'합성 기업 B','PRO','ACTIVE')");
        db.update("insert into member(id,org_id,email,password_hash,name,role,status) values "
                + "(10001,1000,'export71-a@example.test','unused','합성 담당자 A','CORP','ACTIVE'),"
                + "(20001,2000,'export71-b@example.test','unused','합성 담당자 B','CORP','ACTIVE'),"
                + "(30001,null,'export71-staff@example.test','unused','합성 컨설턴트','CONSULTANT','ACTIVE')");
        db.update("insert into framework(code,name,version) values (?,'합성 공시 기준','2026') "
                + "on conflict(code) do nothing", FRAMEWORK);
        db.update("insert into industry(code,name,scheme) values ('IT710','합성 업종','KSIC11') on conflict(code) do nothing");
        db.update("insert into site(id,org_id,name,geom,industry_code,area_ha) values "
                + "(4101,1000,'첫 사업장',ST_SetSRID(ST_MakePoint(127,35),4326),'IT710',1),"
                + "(4102,1000,'두 번째 사업장',ST_SetSRID(ST_MakePoint(128,36),4326),'IT710',2),"
                + "(4201,2000,'다른 기업 사업장',ST_SetSRID(ST_MakePoint(129,37),4326),'IT710',3)");
        db.update("insert into app_setting(key,value) values ('plan.paywall_enabled','false') "
                + "on conflict(key) do update set value=excluded.value");
        tasks.clear();
        captured = syntheticSnapshot();
        when(source.capture(eq(1000L), eq(FRAMEWORK), any(), any())).thenAnswer(invocation -> captured);
        doAnswer(invocation -> {
            tasks.addLast(invocation.getArgument(0));
            return null;
        }).when(executor).execute(any());
    }

    @AfterAll
    void cleanOwnSchema() throws IOException {
        assertThat(SCHEMA).matches("report_export71_[a-f0-9]{32}");
        db.execute("drop schema " + SCHEMA + " cascade");
        Path temporaryRoot = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
        Path target = filesRoot.toAbsolutePath().normalize();
        assertThat(target).isNotEqualTo(temporaryRoot);
        assertThat(target.startsWith(temporaryRoot)).isTrue();
        assertThat(target.getFileName().toString()).startsWith("terre-report71-");
        // 이 클래스가 직접 만든 임시 폴더만 지운다. Files.walk는 심볼릭 링크를 따라가지 않는다.
        try (var paths = Files.walk(target)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                assertThat(path.toAbsolutePath().normalize().startsWith(target)).isTrue();
                Files.deleteIfExists(path);
            }
        }
    }

    @Test
    void createReadListAndDownloadUseRealDatabaseAndFileWithCompanyWideSyntheticSnapshot() throws Exception {
        long id = create(4101L);
        assertThat(tasks).hasSize(1);
        assertThat(db.queryForObject("select status from report_snapshot where id=?", String.class, id)).isEqualTo("QUEUED");
        var stored = json.readTree(db.queryForObject("select data::text from report_snapshot where id=?", String.class, id));
        assertThat(stored.path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(stored.path("sites").size()).isEqualTo(2);
        assertThat(stored.path("sites").get(1).path("name").asString()).isEqualTo("두 번째 사업장");
        assertThat(db.queryForObject("select site_id from report_snapshot where id=?", Long.class, id)).isEqualTo(4101L);
        verify(source).capture(1000, FRAMEWORK, 4101L, new ReportSnapshotSource.Viewer(10001, "CORP", 1000L));
        mvc.perform(get(path(id)).with(authentication(auth(1000))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.filePath").doesNotExist()).andExpect(jsonPath("$.data").doesNotExist());
        mvc.perform(get(path(id) + "/file").with(authentication(auth(1000)))).andExpect(status().isConflict());

        drain();
        var done = mvc.perform(get(path(id)).with(authentication(auth(1000))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.downloadUrl").value(path(id) + "/file")).andReturn().getResponse();
        assertThat(done.getContentAsString()).doesNotContain("filePath", filesRoot.toString(), "schemaVersion");
        mvc.perform(get("/api/v1/report/exports").with(authentication(auth(1000))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        var file = mvc.perform(get(path(id) + "/file").with(authentication(auth(1000))))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(file.getContentType()).isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(file.getHeader("Content-Disposition")).contains("attachment", ".xlsx");
        assertThat(file.getHeader("Cache-Control")).isEqualTo("private, no-store");
        assertThat(workbookText(file.getContentAsByteArray())).contains("첫 사업장", "두 번째 사업장", "처음 정책");
    }

    @Test
    void laterInputAndSourceChangesDoNotChangeSnapshotOrCompletedFile() throws Exception {
        long id = create(4101L);
        String before = data(id);
        captured.put("org", Map.of("id", 1000, "name", "나중 기업 이름"));
        captured.put("sites", List.of(Map.of("id", 4101, "name", "나중 사업장")));
        captured.put("indicators", List.of());
        db.update("update site set name='DB에서 바꾼 사업장',process_text='나중 공정' where id=4101");
        db.update("update organization set name='DB에서 바꾼 기업' where id=1000");
        drain();
        byte[] first = exports.download(actor(1000), id).content();
        assertThat(workbookText(first)).contains("처음 정책", "첫 사업장", "두 번째 사업장")
                .doesNotContain("나중 기업 이름", "나중 사업장", "DB에서 바꾼 사업장");
        assertThat(data(id)).isEqualTo(before);
        assertThat(exports.download(actor(1000), id).content()).containsExactly(first);
        verify(source).capture(1000, FRAMEWORK, 4101L, new ReportSnapshotSource.Viewer(10001, "CORP", 1000L));
    }

    @Test
    void pdfCreationUsesTheSameQueuedWorkflowAndEnforcesDownloadAccess() throws Exception {
        mvc.perform(post("/api/v1/report/exports").contentType(MediaType.APPLICATION_JSON)
                        .content(request(ReportFormat.PDF, null)))
                .andExpect(status().isUnauthorized());
        long id = create(ReportFormat.PDF, 4101L);
        assertThat(exports.get(actor(1000), id).status()).isEqualTo(ReportStatus.QUEUED);
        mvc.perform(get(path(id) + "/file").with(authentication(auth(1000))))
                .andExpect(status().isConflict());
        mvc.perform(get(path(id))).andExpect(status().isUnauthorized());
        mvc.perform(get(path(id) + "/file")).andExpect(status().isUnauthorized());
        mvc.perform(get(path(id)).with(authentication(auth(2000)))).andExpect(status().isNotFound());
        mvc.perform(get(path(id) + "/file").with(authentication(auth(2000))))
                .andExpect(status().isNotFound());
        assertThat(tasks).hasSize(1);
        drain();

        mvc.perform(get(path(id)).with(authentication(auth(1000))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.format").value("PDF"))
                .andExpect(jsonPath("$.downloadUrl").value(path(id) + "/file"));
        var response = mvc.perform(get(path(id) + "/file").with(authentication(auth(1000))))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentType()).isEqualTo("application/pdf");
        assertThat(response.getHeader("Content-Disposition")).contains("attachment", ".pdf");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("private, no-store");
        byte[] content = response.getContentAsByteArray();
        assertThat(new String(content, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(pdfText(content)).contains("합성 기업 A", "첫 사업장", "두 번째 사업장", "처음 정책",
                "이해상충 고지", "처음 이해상충 안내", "합성 출처");
        mvc.perform(get(path(id) + "/file").with(authentication(auth(2000))))
                .andExpect(status().isNotFound());
        mvc.perform(get(path(id) + "/file")).andExpect(status().isUnauthorized());

        db.update("update app_setting set value='true' where key='plan.paywall_enabled'");
        mvc.perform(get(path(id) + "/file").with(authentication(auth(1000))))
                .andExpect(status().isPaymentRequired());
    }

    @Test
    void pdfWorkerAndRepeatedDownloadsKeepTheOriginalDataAndConflictNotice() throws Exception {
        long id = create(ReportFormat.PDF, 4101L);
        String frozen = data(id);
        assertThat(frozen).contains("처음 이해상충 안내");
        captured.put("org", Map.of("id", 1000, "name", "나중 기업 이름"));
        captured.put("sites", List.of(Map.of("id", 4101, "name", "나중 사업장")));
        captured.put("indicators", List.of());
        captured.put("conflictNotice", Map.of("title", "바뀐 고지 제목", "body", List.of("나중 고지 안내")));
        db.update("update organization set name='DB에서 바꾼 기업' where id=1000");
        db.update("update site set name='DB에서 바꾼 사업장' where id=4101");
        drain();
        byte[] first = exports.download(actor(1000), id).content();
        assertThat(pdfText(first)).contains("합성 기업 A", "첫 사업장", "두 번째 사업장", "처음 정책", "처음 이해상충 안내")
                .doesNotContain("나중 기업 이름", "나중 사업장", "DB에서 바꾼 기업", "DB에서 바꾼 사업장", "나중 고지 안내");
        assertThat(data(id)).isEqualTo(frozen);
        worker.build(id);
        assertThat(exports.download(actor(1000), id).content()).containsExactly(first);
        verify(source).capture(1000, FRAMEWORK, 4101L, new ReportSnapshotSource.Viewer(10001, "CORP", 1000L));
    }

    @Test
    void pdfWriterFailureFinishesAsFailedWithoutLeakingOrServingAPartialFile() throws Exception {
        doThrow(new IOException("synthetic/private/pdf/font-path")).when(pdf).export(any());
        long id = create(ReportFormat.PDF, null);
        drain();
        var failed = exports.get(actor(1000), id);
        assertThat(failed.status()).isEqualTo(ReportStatus.FAILED);
        assertThat(failed.filePath()).isNull();
        assertThat(failed.message()).doesNotContain("font-path", "IOException", "synthetic/private");
        assertThat(Files.exists(expectedFile(id, ReportFormat.PDF))).isFalse();
        mvc.perform(get(path(id)).with(authentication(auth(1000))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.downloadUrl").doesNotExist());
        mvc.perform(get(path(id) + "/file").with(authentication(auth(1000))))
                .andExpect(status().isConflict());
    }

    @Test
    void rollbackNeverLeavesAJobOrStartsWorker() {
        var outer = new TransactionTemplate(transactionManager);
        outer.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThatThrownBy(() -> outer.executeWithoutResult(tx -> {
            exports.create(actor(1000), null, ReportFormat.XLSX, FRAMEWORK, null);
            assertThat(tasks).isEmpty();
            throw new IllegalStateException("합성 요청 롤백");
        })).isInstanceOf(IllegalStateException.class).hasMessage("합성 요청 롤백");
        assertThat(tasks).isEmpty();
        assertThat(db.queryForObject("select count(*) from report_snapshot", Integer.class)).isZero();
        verify(executor, never()).execute(any());
    }

    @Test
    void anotherCompanyCannotInspectDownloadOrSelectForeignSite() throws Exception {
        long id = create(4101L);
        mvc.perform(get(path(id)).with(authentication(auth(2000)))).andExpect(status().isNotFound());
        mvc.perform(get(path(id) + "/file").with(authentication(auth(2000)))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/report/exports").param("org", "1000").with(authentication(auth(2000))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/v1/report/exports").with(authentication(auth(1000)))
                        .contentType(MediaType.APPLICATION_JSON).content(request(4201L)))
                .andExpect(status().isNotFound());
        assertThat(db.queryForObject("select count(*) from report_snapshot", Integer.class)).isEqualTo(1);
    }

    @Test
    void queueRejectionIsCommittedAsFailureInsteadOfStayingQueued() throws Exception {
        doThrow(new RejectedExecutionException("합성 대기열 포화")).when(executor).execute(any());
        long id = create(null);
        assertThat(exports.get(actor(1000), id).status()).isEqualTo(ReportStatus.FAILED);
        assertThat(exports.get(actor(1000), id).message()).doesNotContain("RejectedExecutionException", "synthetic");
        assertThat(db.queryForObject("select finished_at is not null from report_snapshot where id=?", Boolean.class, id)).isTrue();
        assertThat(tasks).isEmpty();
    }

    @Test
    void storageFailureDoesNotDeleteAnExistingFileAndIsCommittedAsFailure() throws Exception {
        doThrow(new IOException("synthetic/private/server/path"))
                .when(files).save(anyLong(), anyLong(), any(), any());
        long id = create(null);
        Files.createDirectories(expectedFile(id).getParent());
        byte[] oldFile = {71, 12, 3};
        Files.write(expectedFile(id), oldFile);
        drain();
        var failed = exports.get(actor(1000), id);
        assertThat(failed.status()).isEqualTo(ReportStatus.FAILED);
        assertThat(failed.filePath()).isNull();
        assertThat(failed.message()).doesNotContain("server/path", "IOException");
        assertThat(Files.readAllBytes(expectedFile(id))).containsExactly(oldFile);
        mvc.perform(get(path(id) + "/file").with(authentication(auth(1000)))).andExpect(status().isConflict());
    }

    @Test
    void completionDatabaseFailureRollsBackAndRemovesTheFile() throws Exception {
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("합성 완료 상태 저장 실패");
        }).when(store).complete(anyLong(), any());
        long id = create(null);
        drain();
        var failed = exports.get(actor(1000), id);
        assertThat(failed.status()).isEqualTo(ReportStatus.FAILED);
        assertThat(failed.filePath()).isNull();
        assertThat(Files.exists(expectedFile(id))).isFalse();
    }

    @Test
    void finishedJobIsNotBuiltTwiceOrOverwrittenByLateFailure() throws Exception {
        long id = create(null);
        drain();
        byte[] before = exports.download(actor(1000), id).content();
        var finished = exports.get(actor(1000), id).finishedAt();
        worker.build(id);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx ->
                store.fail(id, "늦게 도착한 합성 실패"));
        assertThat(exports.get(actor(1000), id).status()).isEqualTo(ReportStatus.DONE);
        assertThat(exports.get(actor(1000), id).finishedAt()).isEqualTo(finished);
        assertThat(exports.download(actor(1000), id).content()).containsExactly(before);
    }

    @Test
    void planPolicyForBothFormatsAndUnknownFormatAreRejectedWithoutSnapshotJobs() throws Exception {
        db.update("update app_setting set value='true' where key='plan.paywall_enabled'");
        for (ReportFormat format : ReportFormat.values()) {
            mvc.perform(post("/api/v1/report/exports").with(authentication(auth(1000)))
                            .contentType(MediaType.APPLICATION_JSON).content(request(format, null)))
                    .andExpect(status().isPaymentRequired());
        }
        verify(source, never()).capture(anyLong(), any(), any(), any());
        db.update("update app_setting set value='false' where key='plan.paywall_enabled'");
        mvc.perform(post("/api/v1/report/exports").with(authentication(auth(1000)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"format\":\"DOCX\",\"framework\":\"IT71\"}"))
                .andExpect(status().isBadRequest());
        assertThat(db.queryForObject("select count(*) from report_snapshot", Integer.class)).isZero();
    }

    @Test
    void incompleteSourceFailsInsteadOfGeneratingMisleadingEmptyReport() throws Exception {
        captured = Map.of("sites", List.of());
        mvc.perform(post("/api/v1/report/exports").with(authentication(auth(1000)))
                        .contentType(MediaType.APPLICATION_JSON).content(request(null)))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("REPORT_EXPORT_SOURCE_NOT_READY"));
        assertThat(db.queryForObject("select count(*) from report_snapshot", Integer.class)).isZero();
        assertThat(tasks).isEmpty();
    }

    @Test
    void fileMissingAfterCompletionReturnsNotFoundWithoutDiskPath() throws Exception {
        long id = create(null);
        drain();
        Files.delete(expectedFile(id));
        var response = mvc.perform(get(path(id) + "/file").with(authentication(auth(1000))))
                .andExpect(status().isNotFound()).andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain(filesRoot.toString(), "report-exports");
    }

    private long create(Long site) throws Exception {
        return create(ReportFormat.XLSX, site);
    }

    private long create(ReportFormat format, Long site) throws Exception {
        var response = mvc.perform(post("/api/v1/report/exports").param("org", "2000")
                        .with(authentication(auth(1000))).contentType(MediaType.APPLICATION_JSON).content(request(format, site)))
                .andExpect(status().isAccepted()).andReturn().getResponse();
        JsonNode body = json.readTree(response.getContentAsString());
        assertThat(body.path("status").asString()).isEqualTo("QUEUED");
        return body.path("id").asLong();
    }

    private static String request(Long site) {
        return request(ReportFormat.XLSX, site);
    }

    private static String request(ReportFormat format, Long site) {
        return "{\"format\":\"" + format + "\",\"framework\":\"IT71\",\"siteId\":" + site + "}";
    }

    private static Path temporaryDirectory() {
        try {
            return Files.createTempDirectory("terre-report71-").toAbsolutePath().normalize();
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }
    private static String path(long id) { return "/api/v1/report/exports/" + id; }
    private String data(long id) { return db.queryForObject("select data::text from report_snapshot where id=?", String.class, id); }
    private Path expectedFile(long id) { return expectedFile(id, ReportFormat.XLSX); }
    private Path expectedFile(long id, ReportFormat format) {
        return filesRoot.resolve("uploads/report-exports/1000/" + id + "." + format.name().toLowerCase(java.util.Locale.ROOT));
    }
    private void drain() { while (!tasks.isEmpty()) tasks.removeFirst().run(); }
    private static Actor actor(long org) { return new Actor(org == 1000 ? 10001 : 20001, MemberRole.CORP, org); }
    private static ActorAuthenticationToken auth(long org) {
        var actor = actor(org);
        return new ActorAuthenticationToken(Jwt.withTokenValue("export71-synthetic").header("alg", "none")
                .subject(Long.toString(actor.memberId())).build(), List.of(new SimpleGrantedAuthority("ROLE_CORP")), actor);
    }

    private static Map<String, Object> syntheticSnapshot() {
        var data = new LinkedHashMap<String, Object>();
        data.put("generatedAt", "2026-11-03 12:00");
        data.put("org", Map.of("id", 1000, "name", "합성 기업 A", "plan", "FREE"));
        data.put("framework", Map.of("code", FRAMEWORK, "name", "합성 공시 기준", "version", "2026"));
        data.put("coverage", Map.of("total", 1, "fulfilled", 1, "explained", 0, "pct", 100,
                "counts", Map.of("SECURED", 1, "OBTAINABLE", 0, "CORP_INPUT", 0)));
        data.put("leap", Map.of("basis", "합성 TNFD 요약", "stages", List.of()));
        data.put("indicators", List.of(Map.of("code", "GOV-A", "name", "합성 감독 체계", "pillar", "거버넌스",
                "state", "SECURED", "fulfilled", true, "evidence", List.of(Map.of("valueText", "처음 정책",
                        "verification", "PREDICTED", "origin", "manual", "sourceLabel", "합성 근거")))));
        var sites = new ArrayList<Map<String, Object>>();
        sites.add(Map.of("id", 4101, "name", "첫 사업장", "area_ha", 1));
        sites.add(Map.of("id", 4102, "name", "두 번째 사업장", "area_ha", 2));
        data.put("sites", sites);
        data.put("site", sites.get(0));
        data.put("tableVersions", List.of(Map.of("kind", "INDUSTRY_PRESSURE", "label", "합성 기준표 v1")));
        data.put("sources", List.of("합성 출처"));
        data.put("conflictNotice", Map.of("title", "이해상충 고지", "body", List.of("처음 이해상충 안내")));
        return data;
    }

    private static String pdfText(byte[] bytes) throws IOException {
        PdfReader reader = new PdfReader(bytes);
        try {
            StringBuilder text = new StringBuilder();
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            return text.toString();
        } finally {
            reader.close();
        }
    }

    private static String workbookText(byte[] bytes) throws IOException {
        var values = new StringBuilder();
        var formatter = new DataFormatter();
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            workbook.forEach(sheet -> sheet.forEach(row -> row.forEach(cell ->
                    values.append(formatter.formatCellValue(cell)).append('\n'))));
        }
        return values.toString();
    }
}
