package kr.terre.domain.species;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.domain.species.application.CandidateApprovalService;
import kr.terre.domain.species.model.CandidateRepository;
import kr.terre.domain.species.model.DocumentSpeciesScreener;
import kr.terre.domain.species.model.DocumentSpeciesScreener.Mention;
import kr.terre.domain.species.model.DocumentSpeciesScreener.Result;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 전용 PostGIS의 임시 스키마와 합성 후보만 사용한다. 운영·공유 DB에서는 실행하지 않는다. */
@Tag("integration")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class CandidateApiIntegrationTest {
    private static final String SCHEMA = "candidate_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Path UPLOADS = Path.of("build", SCHEMA, "uploads").toAbsolutePath();
    private static final Actor STAFF = new Actor(1000, MemberRole.CONSULTANT, null);
    private static final Actor ADMIN = new Actor(1001, MemberRole.ADMIN, null);
    private static final Actor CORP = new Actor(101, MemberRole.CORP, 100L);
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired CandidateApprovalService approvals;
    @MockitoBean TokenStore tokenStore;
    @MockitoSpyBean CandidateRepository candidates;
    @MockitoBean DocumentSpeciesScreener documentScreener;

    @DynamicPropertySource static void isolate(DynamicPropertyRegistry p) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_(tiles|candidates)_test(?:\\?.*)?"))
            throw new IllegalStateException("전용 terre_tiles_test 또는 terre_candidates_test DB를 지정해 주세요.");
        p.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        p.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        p.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", ""));
        p.add("spring.flyway.schemas", () -> SCHEMA);
        p.add("spring.flyway.default-schema", () -> SCHEMA);
        p.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        p.add("terre.company-dir", () -> Path.of("build",SCHEMA,"empty-company").toAbsolutePath().toString());
        p.add("terre.company-mapping-file", () -> "");
        p.add("terre.admin-password", () -> "");
        p.add("terre.upload-dir", () -> UPLOADS.toString());
    }

    @BeforeEach void fixtures() throws Exception {
        assertThat(db.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        db.execute("DROP TRIGGER IF EXISTS reject_review ON candidate_review_log");
        db.execute("DROP TRIGGER IF EXISTS reject_update ON species_candidate");
        db.execute("TRUNCATE organization,member,admin_region,species CASCADE");
        db.update("INSERT INTO organization(id,name,contract_status) VALUES(100,'합성 기업','ACTIVE')");
        db.update("""
                INSERT INTO member(id,org_id,email,password_hash,name,role,status) VALUES
                (1000,NULL,'staff@example.test','unused','합성 컨설턴트','CONSULTANT','ACTIVE'),
                (1001,NULL,'admin@example.test','unused','합성 관리자','ADMIN','ACTIVE'),
                (101,100,'corp@example.test','unused','합성 기업 담당자','CORP','ACTIVE')
                """);
        db.update("""
                INSERT INTO admin_region(code,name,full_name,level,geom,source) VALUES
                ('1101000100','합성동','합성도 합성시 합성동','EMD',ST_Multi(ST_MakeEnvelope(126,34,128,36,4326)),'합성'),
                ('1101000200','다른동','합성도 합성시 다른동','EMD',ST_Multi(ST_MakeEnvelope(128,34,129,36,4326)),'합성')
                """);
        db.update("INSERT INTO customer_project(id,org_id,region_code,start_month,created_by) VALUES(10,100,'1101000100','2026-01',1000)");
        db.update("""
                INSERT INTO species(ktsn,korean_name,scientific_name,taxon_group,endangered_grade,source,photo_url,photo_credit,photo_page) VALUES
                ('T100','합성보호종','Test one','합성','I','합성','https://images.example.test/a.jpg','Artist · CC BY 4.0 · source','https://example.test/a'),
                ('T200','다른보호종','Test two','합성','II','합성',NULL,NULL,NULL)
                """);
        db.update("""
                INSERT INTO species_candidate(id,region_code,project_id,ktsn,species_name,grade,source_kind,source_label,source_ref,quote,mention_count,observed_year,license,extractor,file_path,created_by) VALUES
                (1,'1101000100',NULL,'T100','합성보호종','I','PUBLIC_RECORD','합성 공개자료','public:1',NULL,3,2024,'CC BY 4.0','synthetic',NULL,NULL),
                (2,'1101000100',10,'T100','합성보호종','I','DOCUMENT','합성 문서','p.3','합성 인용문',1,NULL,NULL,'synthetic','candidates/10/sample.pdf',1000),
                (3,'1101000200',NULL,'T200','다른보호종','II','MANUAL','합성 입력','manual:3',NULL,NULL,NULL,NULL,NULL,NULL,1001),
                (4,'1101000100',10,NULL,'미매칭종',NULL,'DOCUMENT','다른 합성 문서','p.1',NULL,1,NULL,NULL,'synthetic',NULL,1000)
                """);
        db.update("""
                INSERT INTO species_observation(id,project_id,upload_no,row_no,species_name,ktsn,grade,observed_on,observed_precision,geom)
                VALUES(1,10,1,1,'합성보호종','T100','I','2024-01-01','DAY',ST_SetSRID(ST_MakePoint(127,35),4326))
                """);
        Files.createDirectories(UPLOADS.resolve("candidates/10"));
        Files.writeString(UPLOADS.resolve("candidates/10/sample.pdf"), "%PDF-1.7\nsynthetic document\r\n");
    }

    @AfterAll void cleanup() { db.execute("DROP SCHEMA " + SCHEMA + " CASCADE"); }

    @Test void 문서_후보는_프로젝트와_파일별로_저장하고_재업로드는_검토를_보존한다() throws Exception {
        db.update("INSERT INTO organization(id,name,contract_status) VALUES(200,'다른 합성 기업','ACTIVE')");
        db.update("""
                INSERT INTO customer_project(id,org_id,region_code,start_month,created_by)
                VALUES(11,200,'1101000100','2026-02',1000)
                """);
        db.execute("ALTER TABLE species_candidate ALTER COLUMN id RESTART WITH 5001");
        when(documentScreener.extract(any(), anyString(), anyList())).thenAnswer(invocation -> {
            Path path = invocation.getArgument(0);
            assertThat(Files.readString(path)).startsWith("%PDF");
            List<DocumentSpeciesScreener.Name> names = invocation.getArgument(2);
            assertThat(names).extracting(DocumentSpeciesScreener.Name::ktsn).contains("T100", "T200");
            return extraction(new Mention("T100", "합성보호종", "I", "p.1", 2, "좌표 37.123456 / 127.456789"));
        });
        String before = preservedDigest();
        byte[] original = "%PDF-1.7\noriginal".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var created = uploadDocument(STAFF, 10, "합성 보고서.pdf", original, 201);
        assertThat(created.path("created").asInt()).isEqualTo(1);
        assertThat(created.path("duplicates").asInt()).isZero();
        assertThat(created.toString()).doesNotContain("filePath", "37.123456");
        long id = db.queryForObject("SELECT id FROM species_candidate WHERE document_name IS NOT NULL", Long.class);
        var list = call(STAFF, get("/api/v1/candidates?projectId=10&sourceKind=DOCUMENT"), 200);
        var candidate = list.get(0);
        assertThat(candidate.path("id").asLong()).isEqualTo(id);
        assertThat(candidate.path("sourceLabel").asString()).isEqualTo("합성 보고서.pdf");
        assertThat(candidate.path("sourceRef").asString()).isEqualTo("p.1");
        assertThat(candidate.path("status").asString()).isEqualTo("UNREVIEWED");
        assertThat(candidate.path("quote").isNull()).isTrue();
        mvc.perform(get("/api/v1/candidates/{id}/file", id).with(authentication(token(STAFF))))
                .andExpect(status().isOk()).andExpect(content().bytes(original));
        call(STAFF, put("/api/v1/candidates/{id}/review", id).contentType("application/json")
                .content("{\"status\":\"KEEP\",\"comment\":\"확인\"}"), 200);
        var duplicate = uploadDocument(ADMIN, 10, "다른 이름.pdf", original, 201);
        assertThat(duplicate.path("created").asInt()).isZero();
        assertThat(duplicate.path("duplicates").asInt()).isEqualTo(1);
        assertThat(db.queryForObject("SELECT status FROM species_candidate WHERE id=?", String.class, id)).isEqualTo("KEEP");
        assertThat(uploadDocument(STAFF, 11, "합성 보고서.pdf", original, 201).path("created").asInt()).isEqualTo(1);
        assertThat(uploadDocument(STAFF, 10, "합성 보고서.pdf",
                "%PDF-1.7\nrevised".getBytes(java.nio.charset.StandardCharsets.UTF_8), 201).path("created").asInt()).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM species_candidate WHERE document_name IS NOT NULL", Long.class)).isEqualTo(3);
        assertThat(count("upload_log")).isEqualTo(4);
        assertThat(preservedDigest()).isEqualTo(before);
    }

    @Test void 문서_권한과_파일_실패는_후보를_만들지_않는다() throws Exception {
        long before = savedDocuments();
        byte[] pdf = "%PDF-1.7\nsynthetic".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        uploadDocument(null, 10, "test.pdf", pdf, 401);
        uploadDocument(CORP, 10, "test.pdf", pdf, 403);
        uploadDocument(STAFF, 999, "test.pdf", pdf, 404);
        uploadDocument(STAFF, 10, "test.csv", pdf, 415);
        uploadDocument(STAFF, 10, "test.pdf", new byte[]{1, 2, 3}, 415);
        verifyNoInteractions(documentScreener);
        when(documentScreener.extract(any(), anyString(), anyList())).thenReturn(
                extraction(new Mention("FOREIGN", "조작 종명", "I", "p.1", 1, "조작 인용")));
        uploadDocument(STAFF, 10, "test.pdf", pdf, 503);
        assertThat(count("species_candidate")).isEqualTo(4);
        assertThat(db.queryForObject("SELECT count(*) FROM upload_log WHERE NOT saved", Long.class)).isEqualTo(3);
        assertThat(savedDocuments()).isEqualTo(before);
    }

    @Test void 본문_없음과_후보_없음은_응답을_구분하고_첨부를_정리한다() throws Exception {
        long before = savedDocuments();
        when(documentScreener.extract(any(), anyString(), anyList())).thenReturn(
                new Result("PDF", 1, DocumentSpeciesScreener.EXTRACTOR, List.of(), List.of("NO_TEXT")),
                new Result("PDF", 1, DocumentSpeciesScreener.EXTRACTOR, List.of(), List.of()));
        byte[] pdf = "%PDF-1.7".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var blank = uploadDocument(STAFF, 10, "blank.pdf", pdf, 201);
        assertThat(blank.path("warnings").get(0).asString()).isEqualTo("NO_TEXT");
        assertThat(blank.path("created").asInt()).isZero();
        var noMatch = uploadDocument(STAFF, 10, "report.pdf", pdf, 201);
        assertThat(noMatch.path("warnings").isEmpty()).isTrue();
        assertThat(noMatch.path("created").asInt()).isZero();
        assertThat(count("species_candidate")).isEqualTo(4);
        assertThat(savedDocuments()).isEqualTo(before);
    }

    @Test void 위치_코드는_문서명과_인용문에서_제외하고_DOCX_단일_출처를_저장한다() throws Exception {
        db.execute("ALTER TABLE species_candidate ALTER COLUMN id RESTART WITH 5001");
        String code = "wydmdbbhhd";
        var mention = new Mention("T100", "합성보호종", "I", "단락 1", 1, "수달 관측 " + code);
        when(documentScreener.extract(any(), anyString(), anyList())).thenReturn(
                new Result("DOCX", 1, DocumentSpeciesScreener.EXTRACTOR, List.of(mention), List.of()));
        var created = uploadDocument(STAFF, 10, "현장-" + code + ".docx", new byte[]{'P', 'K', 3, 4}, 201);
        assertThat(created.path("fileName").asString()).isEqualTo("후보 문서.docx");
        assertThat(created.toString()).doesNotContain(code);
        var stored = db.queryForMap("SELECT quote, document_name, source_label, file_path, source_ref "
                + "FROM species_candidate WHERE document_name IS NOT NULL");
        assertThat(stored).containsEntry("quote", null).containsEntry("document_name", "후보 문서.docx")
                .containsEntry("source_ref", "단락 1");
        assertThat(stored.toString()).doesNotContain(code);
        assertThat(db.queryForObject("SELECT file_name FROM upload_log", String.class)).isEqualTo("후보 문서.docx");
        var listed = call(STAFF, get("/api/v1/candidates?projectId=10&sourceKind=DOCUMENT"), 200);
        assertThat(listed.get(0).path("sourceRef").asString()).isEqualTo("단락 1");
        assertThat(listed.get(0).path("quote").isNull()).isTrue();
        assertThat(listed.toString()).doesNotContain(code);
    }

    @Test void 긴_PDF는_읽은_범위만_저장하고_읽지_않은_출처는_거절한다() throws Exception {
        db.execute("ALTER TABLE species_candidate ALTER COLUMN id RESTART WITH 5001");
        var inRange = new Mention("T100", "합성보호종", "I", "p.101", 1, "합성보호종 관찰");
        var outOfRange = new Mention("T100", "합성보호종", "I", "p.501", 1, "합성보호종 관찰");
        when(documentScreener.extract(any(), anyString(), anyList())).thenReturn(
                new Result("PDF", 501, DocumentSpeciesScreener.EXTRACTOR, List.of(inRange), List.of("PDF_PARTIAL:500")),
                new Result("PDF", 501, DocumentSpeciesScreener.EXTRACTOR, List.of(outOfRange), List.of("PDF_PARTIAL:500")));
        byte[] pdf = "%PDF-1.7\nsynthetic".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var accepted = uploadDocument(STAFF, 10, "long.pdf", pdf, 201);
        assertThat(accepted.path("units").asInt()).isEqualTo(501);
        assertThat(accepted.path("warnings").get(0).asString()).contains("앞의 500쪽");
        assertThat(db.queryForObject("SELECT source_ref FROM species_candidate WHERE document_name IS NOT NULL", String.class))
                .isEqualTo("p.101");
        uploadDocument(STAFF, 10, "long.pdf", pdf, 503);
        assertThat(db.queryForObject("SELECT count(*) FROM species_candidate WHERE document_name IS NOT NULL", Long.class))
                .isEqualTo(1);
    }

    @Test void 동시_재업로드와_후보_중간_저장_실패에서_부분_저장을_남기지_않는다() throws Exception {
        long before = savedDocuments();
        db.execute("ALTER TABLE species_candidate ALTER COLUMN id RESTART WITH 5001");
        var first = new Mention("T100", "합성보호종", "I", "p.1", 1, "합성보호종 관찰");
        var second = new Mention("T100", "합성보호종", "I", "p.2", 1, "합성보호종 관찰");
        when(documentScreener.extract(any(), anyString(), anyList())).thenReturn(extraction(first, second));
        byte[] pdf = "%PDF-1.7\nsynthetic".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        db.execute("""
                CREATE FUNCTION reject_second_document_page() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                  IF NEW.document_name IS NOT NULL AND NEW.source_ref='p.2' THEN RAISE EXCEPTION 'synthetic failure'; END IF;
                  RETURN NEW;
                END $$;
                CREATE TRIGGER reject_second_document_page BEFORE INSERT ON species_candidate
                    FOR EACH ROW EXECUTE FUNCTION reject_second_document_page();
                """);
        try {
            uploadDocument(STAFF, 10, "test.pdf", pdf, 503);
            assertThat(count("species_candidate")).isEqualTo(4);
            assertThat(savedDocuments()).isEqualTo(before);
        } finally {
            db.execute("DROP TRIGGER reject_second_document_page ON species_candidate");
            db.execute("DROP FUNCTION reject_second_document_page()");
        }
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        try (var blocker = db.getDataSource().getConnection()) {
            blocker.setAutoCommit(false);
            try (var statement = blocker.prepareStatement("SELECT id FROM customer_project WHERE id=10 FOR NO KEY UPDATE")) {
                statement.executeQuery().close();
            }
            java.util.concurrent.Callable<Integer> request = () -> {
                ready.countDown();
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                return uploadDocument(STAFF, 10, "test.pdf", pdf, 201).path("created").asInt();
            };
            var one = pool.submit(request);
            var two = pool.submit(request);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            int waiting;
            do {
                waiting = db.queryForObject("""
                        SELECT count(*) FROM pg_stat_activity WHERE datname=current_database()
                          AND usename=current_user AND wait_event_type='Lock' AND state='active'
                          AND query LIKE '%customer_project WHERE id=%FOR NO KEY UPDATE%'
                          AND query NOT LIKE '%pg_stat_activity%'
                        """, Integer.class);
                if (waiting < 2) Thread.sleep(20);
            } while (waiting < 2 && System.nanoTime() < deadline);
            assertThat(waiting).isGreaterThanOrEqualTo(2);
            blocker.commit();
            assertThat(List.of(one.get(10, TimeUnit.SECONDS), two.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(2, 0);
            assertThat(count("species_candidate")).isEqualTo(6);
            assertThat(savedDocuments()).isEqualTo(before + 1);
        } finally { pool.shutdownNow(); }
    }

    private static Result extraction(Mention... mentions) {
        return new Result("PDF", 2, DocumentSpeciesScreener.EXTRACTOR, List.of(mentions), List.of());
    }

    private static long savedDocuments() throws Exception {
        Path dir = UPLOADS.resolve("100");
        if (!Files.exists(dir)) return 0;
        try (var files = Files.list(dir)) { return files.count(); }
    }

    private JsonNode uploadDocument(Actor actor, long project, String name, byte[] bytes, int expected) throws Exception {
        var file = new MockMultipartFile("file", name, "application/pdf", bytes);
        return call(actor, multipart("/api/v1/projects/{id}/candidates/document", project).file(file), expected);
    }

    @Test void 후보_조회는_출처와_nullable_필드를_유지하고_실제_경로를_숨긴다() throws Exception {
        JsonNode list = call(STAFF,get("/api/v1/candidates"),200);
        assertThat(list).hasSize(4);
        assertThat(list.get(0).path("id").asLong()).isEqualTo(4);
        var document = call(STAFF,get("/api/v1/candidates?projectId=10&sourceKind=DOCUMENT"),200);
        assertThat(document).hasSize(2);
        assertThat(document.get(1).path("quote").asString()).isEqualTo("합성 인용문");
        assertThat(document.get(1).path("hasFile").asBoolean()).isTrue();
        assertThat(document.get(1).path("project").asString()).isEqualTo("합성 기업 · 합성도 합성시 합성동");
        assertThat(document.toString()).doesNotContain("filePath", "file_path", "candidates/10", "127.0", "geom");
        var counts = call(ADMIN,get("/api/v1/candidates/counts"),200);
        assertThat(counts.path("UNREVIEWED").asInt()).isEqualTo(4);
        assertThat(counts.path("KEEP").asInt()).isZero();
        assertThat(call(STAFF,get("/api/v1/candidates?projectId=999"),200)).isEmpty();
    }

    @Test void 컨설턴트와_관리자가_상태_메모_검토자와_이력을_왕복한다() throws Exception {
        var saved = review(STAFF,1,"KEEP", " 확인 완료 ",200);
        assertThat(saved.path("status").asString()).isEqualTo("KEEP");
        assertThat(saved.path("statusComment").asString()).isEqualTo("확인 완료");
        assertThat(saved.path("reviewedBy").asString()).isEqualTo("합성 컨설턴트");
        assertThat(saved.path("reviewedAt").isNull()).isFalse();
        review(ADMIN,1,"NEED_MORE", "추가 자료 요청",200);
        review(STAFF,1,"EXCLUDED", "근거 불충분",200);
        review(ADMIN,1,"UNREVIEWED", null,200);
        var history = call(STAFF,get("/api/v1/candidates/1/history"),200);
        assertThat(history).hasSize(4);
        assertThat(history.get(0).path("fromStatus").asString()).isEqualTo("UNREVIEWED");
        assertThat(history.get(3).path("toStatus").asString()).isEqualTo("UNREVIEWED");
        assertThat(history.get(3).path("reviewedBy").asString()).isEqualTo("합성 관리자");
        assertThat(db.queryForObject("SELECT reviewed_at FROM species_candidate WHERE id=1", OffsetDateTime.class))
                .isEqualTo(db.queryForObject("SELECT max(reviewed_at) FROM candidate_review_log WHERE candidate_id=1", OffsetDateTime.class));
    }

    @Test void 같은_상태와_메모는_중복_이력을_만들지_않고_메모_수정은_남긴다() throws Exception {
        review(STAFF,1,"KEEP", null,200);
        OffsetDateTime before = db.queryForObject("SELECT reviewed_at FROM species_candidate WHERE id=1",OffsetDateTime.class);
        review(ADMIN,1,"KEEP", "  ",200);
        assertThat(count("candidate_review_log")).isOne();
        assertThat(db.queryForObject("SELECT reviewed_at FROM species_candidate WHERE id=1",OffsetDateTime.class)).isEqualTo(before);
        review(ADMIN,1,"KEEP", "메모 변경",200);
        assertThat(count("candidate_review_log")).isEqualTo(2);
    }

    @Test void 일괄_검토는_중복을_한번만_처리하고_응답은_요청_순서다() throws Exception {
        var saved = bulk(STAFF,List.of(3L,1L,3L,2L),"KEEP",null,200);
        assertThat(saved).hasSize(3);
        assertThat(saved.get(0).path("id").asLong()).isEqualTo(3);
        assertThat(saved.get(1).path("id").asLong()).isOne();
        assertThat(saved.get(2).path("id").asLong()).isEqualTo(2);
        assertThat(count("candidate_review_log")).isEqualTo(3);
        assertThat(call(STAFF,get("/api/v1/candidates?status=KEEP"),200)).hasSize(3);
    }

    @Test void 없는_후보가_섞이면_한건도_변경하지_않는다() throws Exception {
        bulk(STAFF,List.of(1L,999L,2L),"KEEP",null,404);
        assertThat(count("candidate_review_log")).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM species_candidate WHERE status='UNREVIEWED'",Long.class)).isEqualTo(4);
        call(STAFF,get("/api/v1/candidates/999/history"),404);
        review(STAFF,999,"KEEP",null,404);
    }

    @Test void 기업사용자와_미로그인은_원본_조회와_검토를_할수없다() throws Exception {
        for (String path : List.of("/api/v1/candidates","/api/v1/candidates/counts","/api/v1/candidates/2/history","/api/v1/candidates/2/file")) {
            call(CORP,get(path),403); call(null,get(path),401);
        }
        review(CORP,1,"KEEP",null,403);
        bulk(CORP,List.of(1L),"KEEP",null,403);
        review(null,1,"KEEP",null,401);
        bulk(null,List.of(1L),"KEEP",null,401);
        review(CORP,999,"INVALID",null,403);
        assertThat(count("candidate_review_log")).isZero();
    }

    @ParameterizedTest @ValueSource(strings={"NEED_MORE", "EXCLUDED"})
    void 이유가_필수인_상태의_공백을_거절한다(String status) throws Exception {
        review(STAFF,1,status," \t\n",400);
        assertThat(count("candidate_review_log")).isZero();
    }

    @Test void 잘못된_상태_출처_번호_메모_본문을_거절한다() throws Exception {
        for (String path : List.of("?status=ALL","?status=keep","?status=","?sourceKind=UNKNOWN","?projectId=-1"))
            call(STAFF,get("/api/v1/candidates"+path),400);
        review(STAFF,1,"UNKNOWN",null,400);
        review(STAFF,1,null,null,400);
        review(STAFF,1,"KEEP","x".repeat(501),400);
        review(STAFF,1,"KEEP","x\0y",400);
        bulk(STAFF,null,"KEEP",null,400);
        bulk(STAFF,List.of(),"KEEP",null,400);
        bulk(STAFF,Arrays.asList(1L,null),"KEEP",null,400);
        bulk(STAFF,List.of(-1L),"KEEP",null,400);
        call(STAFF,put("/api/v1/candidates/1/review").contentType("application/json").content("{"),400);
        assertThat(count("candidate_review_log")).isZero();
    }

    @ParameterizedTest @ValueSource(strings={"candidate_review_log", "species_candidate"})
    void 이력과_상태_중간_실패는_전체_롤백하고_원문을_로그에_노출하지_않는다(String table, CapturedOutput output) throws Exception {
        String trigger = table.equals("candidate_review_log") ? "reject_review" : "reject_update";
        String operation = table.equals("candidate_review_log") ? "INSERT" : "UPDATE";
        String condition = table.equals("candidate_review_log") ? "NEW.candidate_id=2" : "NEW.id=2";
        db.execute("CREATE OR REPLACE FUNCTION reject_candidate_test() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'synthetic failure' USING DETAIL='합성비밀원문 127.987654321'; END $$");
        db.execute("CREATE TRIGGER "+trigger+" BEFORE "+operation+" ON "+table+" FOR EACH ROW WHEN ("+condition+") EXECUTE FUNCTION reject_candidate_test()");
        bulk(STAFF,List.of(1L,2L),"KEEP","비공개 검토 메모",503);
        assertThat(count("candidate_review_log")).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM species_candidate WHERE status='UNREVIEWED'",Long.class)).isEqualTo(4);
        assertThat(output.getAll()).doesNotContain("합성비밀원문", "127.987654321", "비공개 검토 메모");
    }

    @Test void 같은_후보_동시검토는_직전상태부터_끊김없는_이력을_남긴다() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        CountDownLatch locked = new CountDownLatch(1), release = new CountDownLatch(1);
        doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            if (Thread.currentThread().getName().equals("first-review")) {
                locked.countDown();
                if (!release.await(15,TimeUnit.SECONDS)) throw new IllegalStateException("동시성 테스트 시간 초과");
            }
            return result;
        }).when(candidates).lock(anyList());
        try {
            var first = executor.submit(() -> { Thread.currentThread().setName("first-review"); return review(STAFF,1,"KEEP",null,200); });
            assertThat(locked.await(10,TimeUnit.SECONDS)).isTrue();
            var second = executor.submit(() -> review(ADMIN,1,"EXCLUDED","재검토 제외",200));
            // 두 번째 요청이 실제 Postgres 행 잠금에서 기다린 뒤 이어지는지 확인한다.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            boolean waiting;
            do {
                waiting = Boolean.TRUE.equals(db.queryForObject("""
                        SELECT exists(SELECT 1 FROM pg_stat_activity WHERE datname=current_database()
                          AND usename=current_user AND wait_event_type='Lock' AND state='active'
                          AND query LIKE '%FOR UPDATE OF c%' AND query NOT LIKE '%pg_stat_activity%')
                        """,Boolean.class));
                if (!waiting) Thread.sleep(20);
            } while (!waiting && System.nanoTime() < deadline);
            assertThat(waiting).isTrue();
            assertThat(second.isDone()).isFalse();
            release.countDown();
            first.get(20,TimeUnit.SECONDS); second.get(20,TimeUnit.SECONDS);
            assertThat(db.queryForList("SELECT from_status||'>'||to_status FROM candidate_review_log WHERE candidate_id=1 ORDER BY id",String.class))
                    .containsExactly("UNREVIEWED>KEEP", "KEEP>EXCLUDED");
        } finally { release.countDown(); executor.shutdownNow(); }
    }

    @Test void 순서가_반대인_동시_일괄검토도_완료되고_각_후보의_이력이_연결된다() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try {
            var a = executor.submit(() -> bulk(STAFF,List.of(2L,1L),"KEEP",null,200));
            var b = executor.submit(() -> bulk(ADMIN,List.of(1L,2L),"EXCLUDED","일괄 재검토",200));
            a.get(20,TimeUnit.SECONDS); b.get(20,TimeUnit.SECONDS);
            for (long id : List.of(1L,2L)) {
                var history = db.queryForList("SELECT from_status,to_status FROM candidate_review_log WHERE candidate_id=? ORDER BY id",id);
                assertThat(history).hasSize(2);
                assertThat(history.get(1).get("from_status")).isEqualTo(history.get(0).get("to_status"));
            }
        } finally { executor.shutdownNow(); }
    }

    @Test void 승인_조회는_읍면동과_KTSN을_구분하고_복수후보의_승인을_유지한다() throws Exception {
        assertThat(approvals.approvedSpecies("1101000100")).isEmpty();
        bulk(STAFF,List.of(1L,2L,3L,4L),"KEEP",null,200);
        assertThat(approvals.approvedSpecies("1101000100")).containsExactly("T100");
        assertThat(approvals.approvedSpecies("1101000200")).containsExactly("T200");
        assertThat(approvals.approvedSpecies(null)).isEmpty();
        assertThat(approvals.approvedSpecies("9999999999")).isEmpty();
        review(STAFF,1,"EXCLUDED","공개 후보 제외",200);
        assertThat(approvals.approvedSpecies("1101000100")).containsExactly("T100");
        review(STAFF,2,"NEED_MORE","추가 확인",200);
        assertThat(approvals.approvedSpecies("1101000100")).isEmpty();
    }

    @Test void 검토는_원본_KTSN_사진_보호등급_관측과_과거진단을_수정하지_않는다() throws Exception {
        db.update("INSERT INTO site(id,org_id,name,geom) VALUES(1,100,'합성 사업장',ST_SetSRID(ST_MakePoint(127,35),4326))");
        db.update("INSERT INTO assessment(id,site_id,created_by,radius_m,summary) VALUES(1,1,1000,'{1000}','{\"endangeredVerified\":0}'::jsonb)");
        db.update("INSERT INTO spatial_finding(assessment_id,kind,ref_id,label,radius_m,verification) VALUES(1,'SPECIES','T100','합성보호종',1000,'PREDICTED')");
        String before = preservedDigest();
        bulk(STAFF,List.of(1L,2L,3L,4L),"KEEP",null,200);
        assertThat(preservedDigest()).isEqualTo(before);
        assertThat(count("species_observation")).isOne();
    }

    @Test void 승인_후보만으로_관측을_생성하지_않는다() throws Exception {
        db.update("DELETE FROM species_observation");
        review(STAFF,1,"KEEP",null,200);
        assertThat(approvals.approvedSpecies("1101000100")).containsExactly("T100");
        assertThat(count("species_observation")).isZero();
        assertThat(count("assessment")).isZero();
        assertThat(count("spatial_finding")).isZero();
    }

    @Test void 원본_문서만_직원이_열람하고_없는첨부와_외부경로는_404다() throws Exception {
        mvc.perform(get("/api/v1/candidates/2/file").with(authentication(token(STAFF))))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("X-Content-Type-Options","nosniff"))
                .andExpect(content().bytes(Files.readAllBytes(UPLOADS.resolve("candidates/10/sample.pdf"))));
        call(STAFF,get("/api/v1/candidates/1/file"),404);
        call(STAFF,get("/api/v1/candidates/999/file"),404);
        Files.writeString(UPLOADS.getParent().resolve("outside.pdf"),"synthetic private file");
        db.update("UPDATE species_candidate SET file_path='../outside.pdf' WHERE id=2");
        call(STAFF,get("/api/v1/candidates/2/file"),404);
    }

    @Test void 후보목록은_레퍼런스의_최신_1000건_상한을_지킨다() throws Exception {
        db.update("""
                INSERT INTO species_candidate(id,region_code,ktsn,species_name,source_kind,source_label,source_ref)
                SELECT i+1000,'1101000100','T100','합성보호종','MANUAL','합성 대량 자료',i::text FROM generate_series(10,1110) i
                """);
        assertThat(call(STAFF,get("/api/v1/candidates"),200)).hasSize(1000);
        assertThat(call(STAFF,get("/api/v1/candidates/counts"),200).path("UNREVIEWED").asInt()).isEqualTo(1105);
        bulk(STAFF,java.util.stream.LongStream.rangeClosed(1,1001).boxed().toList(),"KEEP",null,400);
    }

    private JsonNode review(Actor actor,long id,String status,String note,int expected) throws Exception {
        return call(actor,put("/api/v1/candidates/{id}/review",id).contentType("application/json").content(body(null,status,note)),expected);
    }
    private JsonNode bulk(Actor actor,List<Long> ids,String status,String note,int expected) throws Exception {
        return call(actor,post("/api/v1/candidates/review").contentType("application/json").content(body(ids,status,note)),expected);
    }
    private String body(List<Long> ids,String status,String note) {
        Map<String,Object> body = new java.util.LinkedHashMap<>();
        body.put("ids",ids); body.put("status",status); body.put("comment",note);
        return json.writeValueAsString(body);
    }
    private JsonNode call(Actor actor,AbstractMockHttpServletRequestBuilder<?> request,int expected) throws Exception {
        if(actor!=null) request.with(authentication(token(actor)));
        var response = mvc.perform(request).andExpect(status().is(expected));
        if(expected==200) response.andExpect(header().string("Cache-Control","no-store"));
        String content = response.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return json.readTree(content.isBlank() ? "null" : content);
    }
    private ActorAuthenticationToken token(Actor actor) {
        return new ActorAuthenticationToken(Jwt.withTokenValue("synthetic-review-token").header("alg","none")
                .subject(Long.toString(actor.memberId())).build(),List.of(new SimpleGrantedAuthority("ROLE_"+actor.role().name())),actor);
    }
    private long count(String table) { return db.queryForObject("SELECT count(*) FROM "+table,Long.class); }
    private String preservedDigest() {
        List<String> parts = new ArrayList<>();
        for(String table:List.of("species","species_observation","assessment","spatial_finding"))
            parts.add(db.queryForObject("SELECT md5(coalesce(string_agg(to_jsonb(t)::text,',' ORDER BY to_jsonb(t)::text),'')) FROM "+table+" t",String.class));
        return String.join(":",parts);
    }
}
