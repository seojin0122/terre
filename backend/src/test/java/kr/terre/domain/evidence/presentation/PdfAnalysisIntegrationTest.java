package kr.terre.domain.evidence.presentation;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import kr.terre.domain.evidence.application.EvidenceReportQueryService;
import kr.terre.domain.evidence.model.CompanyEvidenceSources;
import kr.terre.domain.evidence.model.CompanyEvidenceReview;
import kr.terre.domain.evidence.model.CompanyReviewRules;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.evidence.model.PdfAnalysisRepository;
import kr.terre.domain.evidence.model.PdfScreener;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class PdfAnalysisIntegrationTest {
    @TempDir static Path dir;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("terre.upload-dir", () -> dir.toString());
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired PdfAnalysisRepository repository;
    @Autowired EvidenceReportQueryService reportEvidence;
    @Autowired CompanyEvidenceSources companySources;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @MockitoBean PdfScreener screener;
    private long org, member, otherOrg, otherMember, upload, item, otherItem;
    private Path file;
    /** 저장소 키. 실제 저장 모양과 같게 "<기업번호>/<이름>" 으로 둔다(절대 경로는 저장소가 거절한다) */
    private String storageKey() { return org+"/"+file.getFileName(); }
    /** 저장소가 열어 주는 실제 경로. 임시 폴더가 링크일 수 있어 toRealPath 로 맞춘다 */
    private Path realFile() throws java.io.IOException { return file.toRealPath(); }
    private ActorAuthenticationToken owner, outsider;
    private final String version = "gms-responses:gpt-6-luna:pdf-evidence-v3";

    @BeforeEach void prepare() throws Exception {
        org = organization(); otherOrg = organization();
        member = member(org); otherMember = member(otherOrg);
        owner = token(member,org);
        outsider = token(otherMember,otherOrg);
        item = item("number"); otherItem = item("text");
        Files.createDirectories(dir.resolve(String.valueOf(org)));
        file = dir.resolve(String.valueOf(org)).resolve(UUID.randomUUID()+".pdf");
        Files.writeString(file,"%PDF-1.7 synthetic");
        upload = jdbc.queryForObject("""
                INSERT INTO upload(org_id,file_name,mime,storage_path,uploaded_by,uploaded_at)
                VALUES(?,'report.pdf','application/pdf',?,?,now()) RETURNING id
                """,Long.class,org,storageKey(),member);
        when(screener.version()).thenReturn(version);
        when(screener.analyze(any(),anyString(),anyList())).thenAnswer(invocation -> success());
    }

    @AfterEach void cleanup() throws Exception {
        for (long o : new long[]{org,otherOrg}) {
            jdbc.update("DELETE FROM pdf_analysis WHERE org_id=?",o);
            jdbc.update("DELETE FROM evidence WHERE org_id=?",o);
            jdbc.update("DELETE FROM upload WHERE org_id=?",o);
        }
        jdbc.update("DELETE FROM indicator WHERE id IN (?,?)",item,otherItem);
        jdbc.update("DELETE FROM member WHERE id IN (?,?)",member,otherMember);
        jdbc.update("DELETE FROM organization WHERE id IN (?,?)",org,otherOrg);
        Files.deleteIfExists(file);
    }

    @Test void 후보를_저장하고_같은_페이지_수치와_정의로_재조회한다() throws Exception {
        JsonNode result = analyze(owner,upload,item);
        long id = result.get("id").asLong();
        assertThat(result.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(result.at("/candidates/0/measurements").size()).isEqualTo(3);
        assertThat(result.at("/candidates/0/verification").asString()).isEqualTo("PREDICTED");
        assertThat(result.at("/candidates/0/requiresInputReview").asBoolean()).isTrue();
        mvc.perform(get("/api/v1/screenings/"+id).with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.candidates[0].quote").value("original table"));
        mvc.perform(get("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isZero();
    }

    @Test void 이미지_후보는_저장_당시_파일에만_연결된다() throws Exception {
        var candidate=new PdfAnalysis.Candidate(item,1,"","사진 관찰",PdfAnalysis.StatementKind.UNCLEAR,
                null,null,List.of(),PdfAnalysis.EvidenceType.IMAGE,List.of(new PdfAnalysis.VisualEvidence(1,"수조가 보임",null)));
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,List.of(candidate),List.of(),null));
        byte[] oldImage={(byte)0xff,(byte)0xd8,1},newImage={(byte)0xff,(byte)0xd8,2};
        String original=Files.readString(file);
        when(screener.renderPage(eq(realFile()),eq("report.pdf"),eq(1),nullable(String.class))).thenAnswer(inv ->
                java.util.Optional.of(Files.readString(file).equals(original)?oldImage:newImage));
        var first=analyze(owner,upload,item);
        String firstUrl=first.at("/candidates/0/visualEvidence/0/previewUrl").asString();
        assertThat(firstUrl).isEqualTo("/api/v1/screenings/"+first.get("id").asLong()+"/pages/1");
        mvc.perform(get(firstUrl).with(authentication(owner))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andExpect(content().bytes(oldImage));
        verify(screener).renderPage(realFile(),"report.pdf",1,first.get("fileSha256").asString());
        mvc.perform(get(firstUrl).with(authentication(outsider))).andExpect(status().isNotFound());
        mvc.perform(get(firstUrl)).andExpect(status().isUnauthorized());
        mvc.perform(get(firstUrl.replace("/pages/1","/pages/0")).with(authentication(owner))).andExpect(status().isBadRequest());
        mvc.perform(get(firstUrl.replace("/pages/1","/pages/2")).with(authentication(owner))).andExpect(status().isNotFound());

        Files.writeString(file,"%PDF-1.7 replacement");
        mvc.perform(get(firstUrl).with(authentication(owner))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/uploads/"+upload+"/pages/1").with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(content().bytes(newImage));
        var second=analyze(owner,upload,item);
        assertThat(second.get("fileSha256").asString()).isNotEqualTo(first.get("fileSha256").asString());
        String secondUrl=second.at("/candidates/0/visualEvidence/0/previewUrl").asString();
        assertThat(secondUrl).isNotEqualTo(firstUrl);
        mvc.perform(get(secondUrl).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().bytes(newImage));

        Files.writeString(file,original);
        mvc.perform(get(firstUrl).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().bytes(oldImage));
        mvc.perform(get(secondUrl).with(authentication(owner))).andExpect(status().isNotFound());
    }

    @Test void 대조한_범위만_검토자가_등록하고_기존_숫자_근거를_유지한다() throws Exception {
        var matched = new PdfAnalysis.VisualRange("BOD", new java.math.BigDecimal("1.20"),
                new java.math.BigDecimal("4.50"), "mg/L", "2024년 1분기 ~ 2025년 2분기", 1,
                List.of(0.1, 0.2, 0.3, 0.4), PdfAnalysis.RangeStatus.OCR_MATCHED);
        var unmatched = new PdfAnalysis.VisualRange("SS", new java.math.BigDecimal("2"), new java.math.BigDecimal("6"),
                "mg/L", null, 1, null, PdfAnalysis.RangeStatus.REVIEW_REQUIRED);
        var candidate = new PdfAnalysis.Candidate(item, 1, "", "range table", PdfAnalysis.StatementKind.UNCLEAR,
                null, null, List.of(), PdfAnalysis.EvidenceType.IMAGE,
                List.of(new PdfAnalysis.VisualEvidence(1, "visible table", "BOD 1.20~4.50 mg/L")), List.of(matched, unmatched));
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,List.of(candidate),List.of(),null));
        var result = analyze(owner, upload, item);
        assertThat(result.at("/candidates/0/visualRanges").size()).isEqualTo(2);
        assertThat(result.at("/candidates/0/visualRanges/0/lowerBound").decimalValue()).isEqualByComparingTo("1.20");
        String url = "/api/v1/screenings/" + result.get("id").asLong() + "/candidates/0/range-evidence";
        var consultant = new ActorAuthenticationToken(
                Jwt.withTokenValue("test-reviewer").header("alg","none").subject(Long.toString(otherMember)).build(),
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_CONSULTANT")),
                new Actor(otherMember, MemberRole.CONSULTANT, null));
        String selected = "{\"rangeOrdinals\":[0]}";
        mvc.perform(post(url).with(authentication(owner)).contentType(MediaType.APPLICATION_JSON).content(selected))
                .andExpect(status().isForbidden());
        mvc.perform(post(url).with(authentication(consultant)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0,1]}")).andExpect(status().isBadRequest());
        mvc.perform(get(url).with(authentication(consultant))).andExpect(status().isNotFound());
        saveEvidence("2", "mg/L");
        String first = mvc.perform(post(url).with(authentication(consultant)).contentType(MediaType.APPLICATION_JSON).content(selected))
                .andExpect(status().isOk()).andExpect(jsonPath("$.details.reviewedBy").value(otherMember))
                .andExpect(jsonPath("$.details.ranges[0].lowerBound").value(1.2))
                .andReturn().getResponse().getContentAsString();
        long analysisId = result.get("id").asLong();
        jdbc.update("UPDATE pdf_analysis SET status='PROCESSING' WHERE id=?", analysisId);
        mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().json(first));
        mvc.perform(get(url).with(authentication(consultant))).andExpect(status().isOk()).andExpect(content().json(first));
        mvc.perform(get(url).with(authentication(outsider))).andExpect(status().isNotFound());
        mvc.perform(post(url).with(authentication(consultant)).contentType(MediaType.APPLICATION_JSON).content(selected))
                .andExpect(status().isNotFound());
        jdbc.update("UPDATE pdf_analysis SET status='SUCCEEDED' WHERE id=?", analysisId);
        mvc.perform(post(url).with(authentication(consultant)).contentType(MediaType.APPLICATION_JSON).content(selected))
                .andExpect(status().isOk()).andExpect(content().json(first));
        mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().json(first));
        mvc.perform(get(url).with(authentication(outsider))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=? AND pdf_range_details IS NOT NULL AND value_num IS NULL",
                Long.class, org)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT value_num FROM evidence WHERE org_id=? AND origin_key='manual'",
                java.math.BigDecimal.class, org)).isEqualByComparingTo("2");
    }

    @Test void 같은_요청과_항목_순서_변경은_같은_실행이다() throws Exception {
        var a=analyze(owner,upload,item,otherItem);
        var b=analyze(owner,upload,otherItem,item);
        assertThat(a.get("id").asLong()).isEqualTo(b.get("id").asLong());
        verify(screener,times(1)).analyze(any(),anyString(),anyList());
    }

    @Test void 다른_기업_파일과_실행은_404다() throws Exception {
        var a=analyze(owner,upload,item);
        mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(outsider))
                .contentType(MediaType.APPLICATION_JSON).content(body(item))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/screenings/"+a.get("id").asLong()).with(authentication(outsider)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/uploads/"+upload+"/screenings").with(authentication(outsider)))
                .andExpect(status().isNotFound());
        verify(screener,times(1)).analyze(any(),anyString(),anyList());
    }

    @Test void 없는_파일과_실행은_404다() throws Exception {
        mvc.perform(post("/api/v1/uploads/9223372036854775807/screenings").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(body(item))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/screenings/9223372036854775807").with(authentication(owner))).andExpect(status().isNotFound());
        verify(screener,never()).analyze(any(),anyString(),anyList());
    }

    @Test void 없는_항목과_비활성_항목은_거부한다() throws Exception {
        jdbc.update("UPDATE indicator SET active=false WHERE id=?",item);
        for (long id : new long[]{item,Long.MAX_VALUE}) {
            mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                    .contentType(MediaType.APPLICATION_JSON).content(body(id))).andExpect(status().isNotFound());
        }
        verify(screener,never()).analyze(any(),anyString(),anyList());
    }

    @Test void 중복_빈_잘못된_항목_요청은_400이다() throws Exception {
        for (String content : List.of(body(item,item),"{\"indicatorIds\":[]}","{\"indicatorIds\":[null]}","{\"indicatorIds\":[-1]}")) {
            mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                    .contentType(MediaType.APPLICATION_JSON).content(content)).andExpect(status().isBadRequest());
        }
        verify(screener,never()).analyze(any(),anyString(),anyList());
    }

    @Test void 로그인하지_않으면_401이다() throws Exception {
        mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").contentType(MediaType.APPLICATION_JSON).content(body(item)))
                .andExpect(status().isUnauthorized());
    }

    @Test void 실패_후_재시도는_같은_실행의_시도수만_늘린다() throws Exception {
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(result(PdfAnalysis.Status.FAILED,"ANALYSIS_TIMEOUT"),success());
        var a=analyze(owner,upload,item); var b=analyze(owner,upload,item);
        assertThat(a.get("status").asString()).isEqualTo("FAILED");
        assertThat(a.get("id").asLong()).isEqualTo(b.get("id").asLong());
        assertThat(b.get("attempts").asInt()).isEqualTo(2);
        assertThat(b.get("status").asString()).isEqualTo("SUCCEEDED");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 전부_실패한_재시도는_실패_상태와_단위를_보존한다(boolean transportFailure) throws Exception {
        var failed = new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.FAILED,"UPSTREAM_REJECTED");
        var failure = new PdfAnalysis.Result(PdfAnalysis.Status.FAILED,version,1,List.of(),List.of(),
                "UPSTREAM_REJECTED",List.of(failed));
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(failure);
        var first = analyze(owner,upload,item);
        if (transportFailure) {
            when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class)))
                    .thenThrow(new IllegalStateException("synthetic transport failure"));
        } else {
            when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class))).thenReturn(failure);
        }
        var second = analyze(owner,upload,item);
        assertThat(second.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertThat(second.get("status").asString()).isEqualTo("FAILED");
        assertThat(second.get("attempts").asInt()).isEqualTo(2);
        assertThat(second.get("candidates").size()).isZero();
        assertThat(second.get("errorCode").asString()).isEqualTo(transportFailure ? "PROCESSING_FAILED" : "UPSTREAM_REJECTED");
        assertThat(repository.find(first.get("id").asLong()).orElseThrow().units()).containsExactly(failed);
        verify(screener).analyze(any(),anyString(),anyList(),argThat(resume ->
                resume.candidates().isEmpty() && resume.units().equals(List.of(failed))));

        var completed = new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.SUCCEEDED,null);
        doReturn(new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,success().candidates(),List.of(),null,
                List.of(completed))).when(screener).analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class));
        var third = analyze(owner,upload,item);
        assertThat(third.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(third.get("attempts").asInt()).isEqualTo(3);
        assertThat(repository.find(first.get("id").asLong()).orElseThrow().units()).containsExactly(completed);
    }

    @Test void 본문없음_미지원_손상_근거없음을_구분해_저장한다() throws Exception {
        for (var state : List.of(PdfAnalysis.Status.NO_TEXT,PdfAnalysis.Status.NO_EVIDENCE,
                PdfAnalysis.Status.UNSUPPORTED,PdfAnalysis.Status.INVALID_FILE)) {
            Files.writeString(file,"%PDF-1.7 "+state);
            when(screener.analyze(any(),anyString(),anyList())).thenReturn(result(state,null));
            assertThat(analyze(owner,upload,item).get("status").asString()).isEqualTo(state.name());
        }
        assertThat(repository.findByUpload(upload)).hasSize(4);
    }

    @Test void 시간초과는_실패로_저장하고_재시도해도_기존_근거와_이전_결과는_유지한다() throws Exception {
        saveEvidence("12","m³");
        var original=analyze(owner,upload,item);
        Files.writeString(file,"%PDF-1.7 changed for timeout");
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(result(PdfAnalysis.Status.FAILED,"ANALYSIS_TIMEOUT"),success());
        var failed=analyze(owner,upload,item);
        assertThat(failed.get("errorCode").asString()).isEqualTo("ANALYSIS_TIMEOUT");
        assertThat(failed.get("status").asString()).isEqualTo("FAILED");
        var retry=analyze(owner,upload,item);
        assertThat(retry.get("id").asLong()).isEqualTo(failed.get("id").asLong());
        assertThat(retry.get("attempts").asInt()).isEqualTo(2);
        assertThat(repository.find(original.get("id").asLong()).orElseThrow().candidates()).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT value_num::text FROM evidence WHERE org_id=?",String.class,org)).startsWith("12");
    }

    @Test void 정의를_바꾸면_새_실행이고_이전_정의는_보존된다() throws Exception {
        long a=analyze(owner,upload,item).get("id").asLong();
        jdbc.update("UPDATE indicator SET name='changed',required_data='new requirements' WHERE id=?",item);
        long b=analyze(owner,upload,item).get("id").asLong();
        assertThat(a).isNotEqualTo(b);
        assertThat(repository.find(a).orElseThrow().indicators().get(0).name()).isEqualTo("synthetic item");
        assertThat(repository.find(b).orElseThrow().indicators().get(0).requirements()).contains("new requirements");
    }

    @ParameterizedTest
    @ValueSource(strings={"name", "required_data", "input_type", "site_scoped"})
    void 분석후_정의가_바뀌면_새_승인은_409이고_이전_승인과_분석은_조회된다(String field) throws Exception {
        matchedRanges();
        var first=analyze(owner,upload,item);
        long id=first.get("id").asLong();
        String url="/api/v1/screenings/"+id+"/candidates/0/range-evidence";
        String approval=mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Object value=field.equals("site_scoped")?true:field.equals("input_type")?"text":"changed requirements";
        jdbc.update("UPDATE indicator SET "+field+"=? WHERE id=?",value,item);
        mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PDF_ANALYSIS_DEFINITION_CHANGED"));
        mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().json(approval));
        assertThat(repository.find(id).orElseThrow().indicators().get(0).name()).isEqualTo("synthetic item");
        jdbc.update("UPDATE indicator SET active=false WHERE id=?",item);
        mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isNotFound());
        mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().json(approval));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isEqualTo(1);
    }

    @Test void 등록_트랜잭션이_끝날때까지_지표_갱신을_막고_변경뒤_옛후보_등록은_거부한다() throws Exception {
        matchedRanges();
        long id=analyze(owner,upload,item).get("id").asLong();
        var analysis=repository.find(id).orElseThrow();
        var candidate=analysis.candidates().get(0);
        var registered=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var started=new java.util.concurrent.CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var approved=pool.submit(() -> new org.springframework.transaction.support.TransactionTemplate(transactions).execute(tx -> {
                var saved=repository.registerRanges(analysis,candidate,null,"reviewed range",
                        new PdfAnalysis.RangeDetails(id,0,otherMember,candidate.visualRanges()));
                registered.countDown();
                try { if(!release.await(5,java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("test release timed out"); }
                catch(InterruptedException e) { Thread.currentThread().interrupt();throw new IllegalStateException(e); }
                return saved;
            }));
            assertThat(registered.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var updated=pool.submit(() -> { started.countDown();return jdbc.update("UPDATE indicator SET required_data='new definition' WHERE id=?",item); });
            assertThat(started.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> updated.get(150,java.util.concurrent.TimeUnit.MILLISECONDS)).isInstanceOf(java.util.concurrent.TimeoutException.class);
            release.countDown();
            assertThat(approved.get(5,java.util.concurrent.TimeUnit.SECONDS)).isNotNull();
            assertThat(updated.get(5,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1);
            assertThatThrownBy(() -> repository.registerRanges(analysis,candidate,null,"old range",
                    new PdfAnalysis.RangeDetails(id,0,otherMember,candidate.visualRanges())))
                    .isInstanceOf(kr.terre.global.exception.CustomException.class)
                    .extracting("errorCode").isEqualTo(kr.terre.global.exception.ErrorCode.PDF_ANALYSIS_DEFINITION_CHANGED);
        } finally { release.countDown();pool.shutdownNow(); }
    }

    @ParameterizedTest
    @CsvSource({"VISUAL_RENDER_FAILED,EXPIRED_TRANSPORT", "UNAPPLIED_REDACTION,PREFIX",
            "VISUAL_PAGE_COUNT_MISMATCH,PREFIX", "UNAPPLIED_REDACTION,UNITS", "VISUAL_RENDER_FAILED,TRANSPORT",
            "FILE_UNAVAILABLE,NULL_SOURCE", "UNSUPPORTED_FILE,UNKNOWN_SOURCE"})
    void 재시도_중단과_잘못된_응답은_원문_차단을_유지하고_검증된_완료만_해제한다(String sourceCode, String scenario) throws Exception {
        var candidate=matchedRanges();
        var second=new PdfAnalysis.Candidate(item,1,candidate.quote()+" 두 번째 원문",candidate.valueText(),
                candidate.statementKind(),candidate.period(),candidate.scope(),candidate.measurements(),candidate.evidenceType(),
                candidate.visualEvidence(),candidate.visualRanges(),candidate.ocrRegions());
        var completed=new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.SUCCEEDED,null);
        var failed=new PdfAnalysis.AnalysisUnit(2,2,List.of(item),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT");
        var candidates=List.of(candidate,second);
        var partial=new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,version,2,candidates,List.of(),null,List.of(completed,failed));
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(partial);
        long id=analyze(owner,upload,item).get("id").asLong();
        String url="/api/v1/screenings/"+id+"/candidates/0/range-evidence";
        String approval=mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String request=json.writeValueAsString(java.util.Map.of("indicatorIds",List.of(item),"retry",true));
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class)))
                .thenReturn(scenario.equals("NULL_SOURCE") ? result(PdfAnalysis.Status.INVALID_FILE,null)
                        : scenario.equals("UNKNOWN_SOURCE") ? result(PdfAnalysis.Status.UNSUPPORTED,"UNKNOWN_SOURCE_FAILURE")
                        : result(PdfAnalysis.Status.INVALID_FILE,sourceCode));
        retryAnalysis(request).andExpect(jsonPath("$.errorCode").value(sourceCode));

        if(scenario.equals("EXPIRED_TRANSPORT")) {
            var snapshot=repository.find(id).orElseThrow();
            var acquired=retryClaim(snapshot);
            assertThat(acquired.acquired()).isTrue();
            assertThat(acquired.analysis().status()).isEqualTo(PdfAnalysis.Status.PROCESSING);
            assertThat(acquired.analysis().errorCode()).isEqualTo(sourceCode);
            jdbc.update("UPDATE pdf_analysis SET lease_until=clock_timestamp()-interval '1 second' WHERE id=?",id);
        }
        PdfAnalysis.Result untrusted;
        if(scenario.equals("PREFIX")) {
            untrusted=new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,2,List.of(second,candidate),List.of(),null,
                    List.of(completed,new PdfAnalysis.AnalysisUnit(2,2,List.of(item),PdfAnalysis.UnitStatus.SUCCEEDED,null)));
        } else if(scenario.equals("UNITS")) {
            untrusted=new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,2,candidates,List.of(),null,List.of());
        } else untrusted=result(PdfAnalysis.Status.FAILED,"ANALYZER_UNAVAILABLE");
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class))).thenReturn(untrusted);
        retryAnalysis(request).andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.errorCode").value(sourceCode));
        var blocked=repository.find(id).orElseThrow();
        assertThat(blocked.candidates()).containsExactly(candidate,second);
        assertThat(blocked.units()).containsExactly(completed,failed);
        assertThat(blocked.warnings()).contains(scenario.equals("PREFIX")||scenario.equals("UNITS")
                ?"INVALID_ANALYZER_OUTPUT":"ANALYZER_UNAVAILABLE");
        mvc.perform(post(url.replace("/candidates/0/","/candidates/1/")).with(authentication(consultant()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"rangeOrdinals\":[0]}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("UPLOAD_PAGE_NOT_FOUND"));
        mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().json(approval));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isEqualTo(1);
        var captured=companySources.capture(org,new kr.terre.domain.evidence.model.CompanyEvidenceReview.Criteria(
                java.time.LocalDate.of(2020,1,1),java.time.LocalDate.of(2030,12,31)),version);
        var document=new kr.terre.domain.evidence.model.CompanyEvidenceReview.DocumentResult("UPLOAD:"+upload,
                blocked.status().name(),id,blocked.candidates(),blocked.indicators(),blocked.errorCode());
        assertThat(kr.terre.domain.evidence.model.CompanyReviewRules.sources(captured.snapshot(),List.of(document)))
                .noneMatch(s -> s.kind().equals("PDF_CANDIDATE"));

        var allCompleted=List.of(completed,new PdfAnalysis.AnalysisUnit(2,2,List.of(item),PdfAnalysis.UnitStatus.SUCCEEDED,null));
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class))).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,2,candidates,List.of(),null,allCompleted));
        retryAnalysis(request).andExpect(jsonPath("$.status").value("SUCCEEDED")).andExpect(jsonPath("$.errorCode").isEmpty());
        mvc.perform(post(url.replace("/candidates/0/","/candidates/1/")).with(authentication(consultant()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"rangeOrdinals\":[0]}"))
                .andExpect(status().isOk());
        mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().json(approval));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(booleans={false,true})
    void 승인_사전검사_후_재시도가_선점하면_잠금_안의_최신_실행으로_등록을_판정한다(boolean completedBeforeApproval) throws Exception {
        var candidate=matchedRanges();
        var failed=new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT");
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,version,1,List.of(candidate),List.of(),null,List.of(failed)));
        long id=analyze(owner,upload,item).get("id").asLong();
        var gate=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var locked=pool.submit(() -> new org.springframework.transaction.support.TransactionTemplate(transactions).execute(tx -> {
                jdbc.queryForObject("SELECT id FROM indicator WHERE id=? FOR NO KEY UPDATE",Long.class,item);
                gate.countDown();
                awaitTestLatch(release);
                return true;
            }));
            assertThat(gate.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var approval=pool.submit(() -> mvc.perform(post("/api/v1/screenings/"+id+"/candidates/0/range-evidence")
                    .with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON).content("{\"rangeOrdinals\":[0]}"))
                    .andReturn().getResponse());
            awaitDatabaseLock("%SELECT id FROM indicator WHERE id=%FOR SHARE%");
            var claim=retryClaim(repository.find(id).orElseThrow());
            assertThat(claim.acquired()).isTrue();
            assertThat(repository.find(id).orElseThrow().status()).isEqualTo(PdfAnalysis.Status.PROCESSING);
            if(completedBeforeApproval) assertThat(repository.complete(id,claim.token(),new PdfAnalysis.Result(
                    PdfAnalysis.Status.SUCCEEDED,version,1,List.of(candidate),List.of(),null,
                    List.of(new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.SUCCEEDED,null))))).isTrue();
            release.countDown();
            assertThat(locked.get(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(approval.get(10,java.util.concurrent.TimeUnit.SECONDS).getStatus()).isEqualTo(completedBeforeApproval?200:404);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org))
                    .isEqualTo(completedBeforeApproval?1:0);
        } finally { release.countDown();pool.shutdownNow(); }
    }

    @Test void 승인_트랜잭션이_선점하면_재확보는_저장_완료까지_기다리고_기존_승인_GET은_유지한다() throws Exception {
        var candidate=matchedRanges();
        var failed=new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT");
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,version,1,List.of(candidate),List.of(),null,List.of(failed)));
        long id=analyze(owner,upload,item).get("id").asLong();
        var snapshot=repository.find(id).orElseThrow();
        var stored=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var approval=pool.submit(() -> new org.springframework.transaction.support.TransactionTemplate(transactions).execute(tx -> {
                var saved=repository.registerRanges(snapshot,candidate,null,"reviewed range",
                        new PdfAnalysis.RangeDetails(id,0,otherMember,candidate.visualRanges()));
                stored.countDown();awaitTestLatch(release);return saved;
            }));
            assertThat(stored.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var retried=pool.submit(() -> retryClaim(snapshot));
            awaitDatabaseLock("%INSERT INTO pdf_analysis%ON CONFLICT%");
            assertThat(retried.isDone()).isFalse();
            release.countDown();
            var saved=approval.get(10,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(retried.get(10,java.util.concurrent.TimeUnit.SECONDS).acquired()).isTrue();
            assertThat(repository.find(id).orElseThrow().status()).isEqualTo(PdfAnalysis.Status.PROCESSING);
            String url="/api/v1/screenings/"+id+"/candidates/0/range-evidence";
            mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(saved.id()));
            mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isNotFound());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isEqualTo(1);
        } finally { release.countDown();pool.shutdownNow(); }
    }

    @Test void 과거_단위_JSON의_시도횟수와_후보_추가필드가_없어도_조회와_재시도가_가능하다() throws Exception {
        var candidate=success().candidates().get(0);
        var failed=new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT");
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,version,1,List.of(candidate),List.of(),null,List.of(failed)));
        long id=analyze(owner,upload,item).get("id").asLong();
        jdbc.update("UPDATE pdf_analysis SET units=jsonb_set(units,'{0}',(units->0)-'attempts') WHERE id=?",id);
        jdbc.update("UPDATE pdf_evidence_candidate SET payload=payload-'visualRanges'-'ocrRegions' WHERE analysis_id=?",id);
        mvc.perform(get("/api/v1/screenings/"+id).with(authentication(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.units[0].attempts").value(0))
                .andExpect(jsonPath("$.candidates[0].visualRanges").isEmpty())
                .andExpect(jsonPath("$.candidates[0].ocrRegions").isEmpty());
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class))).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,List.of(candidate),List.of(),null,
                        List.of(new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.SUCCEEDED,null,1))));
        retryAnalysis(json.writeValueAsString(java.util.Map.of("indicatorIds",List.of(item),"retry",true)))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        verify(screener).analyze(any(),anyString(),anyList(),argThat(resume ->
                resume.candidates().equals(List.of(candidate)) && resume.units().equals(List.of(failed))));
    }

    @ParameterizedTest
    @ValueSource(strings={"SOURCE","CANDIDATE"})
    void 저장_잠금_안에서_원문_차단과_후보_변경을_다시_대조해_이전_스냅샷_등록을_막는다(String changed) throws Exception {
        var candidate=matchedRanges();
        long id=analyze(owner,upload,item).get("id").asLong();
        var snapshot=repository.find(id).orElseThrow();
        if(changed.equals("SOURCE")) jdbc.update("UPDATE pdf_analysis SET error_code='UNAPPLIED_REDACTION' WHERE id=?",id);
        else jdbc.update("UPDATE pdf_evidence_candidate SET payload=jsonb_set(payload,'{quote}',to_jsonb('changed quote'::text)) "
                +"WHERE analysis_id=? AND ordinal=0",id);
        assertThatThrownBy(() -> repository.registerRanges(snapshot,candidate,null,"stale range",
                new PdfAnalysis.RangeDetails(id,0,otherMember,candidate.visualRanges())))
                .isInstanceOf(kr.terre.global.exception.CustomException.class).extracting("errorCode")
                .isEqualTo(changed.equals("SOURCE")?kr.terre.global.exception.ErrorCode.UPLOAD_PAGE_NOT_FOUND
                        :kr.terre.global.exception.ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isZero();
    }

    private void awaitDatabaseLock(String queryPattern) throws InterruptedException {
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while(System.nanoTime()<deadline) {
            if(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() "
                    +"AND wait_event_type='Lock' AND query LIKE ?",Long.class,queryPattern)>0) return;
            Thread.sleep(10);
        }
        throw new AssertionError("격리 DB에서 요청의 실제 잠금 대기를 확인하지 못했습니다.");
    }

    private void awaitTestLatch(java.util.concurrent.CountDownLatch latch) {
        try { if(!latch.await(15,java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("test release timed out"); }
        catch(InterruptedException e) { Thread.currentThread().interrupt();throw new IllegalStateException(e); }
    }

    private PdfAnalysisRepository.Claim retryClaim(PdfAnalysis snapshot) {
        String requestHash=jdbc.queryForObject("SELECT request_hash FROM pdf_analysis WHERE id=?",String.class,snapshot.id());
        return repository.claim(snapshot.uploadId(),snapshot.orgId(),member,requestHash,snapshot.fileSha256(),version,snapshot.indicators(),true);
    }

    private org.springframework.test.web.servlet.ResultActions retryAnalysis(String request) throws Exception {
        return mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk());
    }

    @Test void 분석기_버전이_바뀌면_새_실행을_만들고_이전_분석은_그대로다() throws Exception {
        when(screener.version()).thenReturn("gms-responses:gpt-6-luna:pdf-evidence-v9");
        when(screener.analyze(any(),anyString(),anyList())).thenAnswer(inv -> new PdfAnalysis.Result(
                PdfAnalysis.Status.SUCCEEDED,screener.version(),1,success().candidates(),List.of(),null));
        var old=analyze(owner,upload,item);
        when(screener.version()).thenReturn("gms-responses:gpt-6-luna:pdf-evidence-v10");
        var latest=analyze(owner,upload,item);
        assertThat(latest.get("id").asLong()).isNotEqualTo(old.get("id").asLong());
        assertThat(repository.find(old.get("id").asLong()).orElseThrow().extractor()).endsWith("v9");
        assertThat(repository.find(latest.get("id").asLong()).orElseThrow().extractor()).endsWith("v10");
        assertThat(repository.find(old.get("id").asLong()).orElseThrow().candidates()).isEqualTo(repository.find(latest.get("id").asLong()).orElseThrow().candidates());
    }

    @ParameterizedTest
    @ValueSource(booleans={false,true})
    void 이전_분석기의_새_승인은_거부하되_기존_동일_승인은_그대로_반환한다(boolean alreadyApproved) throws Exception {
        String oldVersion="gms-responses:gpt-6-luna:pdf-evidence-v9";
        when(screener.version()).thenReturn(oldVersion);
        var cut=new PdfAnalysis.VisualRange("BOD",new java.math.BigDecimal("1.20"),new java.math.BigDecimal("4.50"),
                "mg/L","2024년 1분기 ~ 2025년 2분기",1,List.of(0.1,0.2,0.3,0.4),PdfAnalysis.RangeStatus.OCR_MATCHED);
        var other=new PdfAnalysis.VisualRange("SS",new java.math.BigDecimal("2"),new java.math.BigDecimal("6"),
                "mg/L","2024년 1분기 ~ 2025년 2분기",1,List.of(0.2,0.3,0.4,0.5),PdfAnalysis.RangeStatus.OCR_MATCHED);
        var candidate=new PdfAnalysis.Candidate(item,1,"BOD 91.20~94.50 mg/L","BOD 91.20~94.50 mg/L",
                PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of(),PdfAnalysis.EvidenceType.OCR,List.of(),List.of(cut,other),
                List.of(List.of(0.1,0.2,0.3,0.4)));
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,
                oldVersion,1,List.of(candidate),List.of(),null));
        var stored=analyze(owner,upload,item);
        String url="/api/v1/screenings/"+stored.get("id").asLong()+"/candidates/0/range-evidence";
        String approval=null;
        if(alreadyApproved) approval=mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        when(screener.version()).thenReturn("gms-responses:gpt-6-luna:pdf-evidence-v10");
        var repeat=mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}"));
        if(alreadyApproved) {
            repeat.andExpect(status().isOk()).andExpect(content().json(approval));
            mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().json(approval));
            mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"rangeOrdinals\":[1]}")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("PDF_RANGE_ALREADY_REGISTERED"));
        } else {
            repeat.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PDF_ANALYSIS_VERSION_CHANGED"));
            mvc.perform(get(url).with(authentication(owner))).andExpect(status().isNotFound());
        }
        assertThat(repository.find(stored.get("id").asLong()).orElseThrow().candidates()).containsExactly(candidate);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isEqualTo(alreadyApproved?1:0);
    }

    @Test void 기존_근거는_유지하고_명시적으로_고른_수치만_기존_API로_저장한다() throws Exception {
        saveEvidence("12","m³");
        analyze(owner,upload,item);
        assertThat(jdbc.queryForObject("SELECT value_num::text FROM evidence WHERE org_id=?",String.class,org))
                .startsWith("12");
        saveEvidence("65600","m³");
        var saved=repository.findByUpload(upload).get(0);
        assertThat(saved.candidates().get(0).measurements()).hasSize(3);
        assertThat(jdbc.queryForObject("SELECT verification FROM evidence WHERE org_id=?",String.class,org))
                .isEqualTo("PREDICTED");
    }

    @Test void 동시_실행_확보는_하나만_성공한다() throws Exception {
        var pool=Executors.newFixedThreadPool(4);
        try {
            List<Callable<PdfAnalysisRepository.Claim>> calls=new ArrayList<>();
            for(int i=0;i<8;i++) calls.add(() -> claim("concurrent"));
            var results=pool.invokeAll(calls);
            int acquired=0;
            for(var f:results) if(f.get().acquired()) acquired++;
            assertThat(acquired).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void 만료_실행을_재확보한_뒤_옛_실행은_저장하지_못한다() {
        var a=claim("expired");
        jdbc.update("UPDATE pdf_analysis SET lease_until=now()-interval '1 second' WHERE id=?",a.analysis().id());
        var b=claim("expired");
        assertThat(b.acquired()).isTrue();
        assertThat(repository.complete(a.analysis().id(),a.token(),success())).isFalse();
        assertThat(repository.complete(b.analysis().id(),b.token(),success())).isTrue();
    }

    @Test void 후보_중간_저장_실패는_상태와_모든_후보를_롤백한다() {
        var claim=claim("rollback");
        var invalid=new PdfAnalysis.Candidate(Long.MAX_VALUE,1,"invalid","invalid",PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of());
        var bad=new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,List.of(success().candidates().get(0),invalid),List.of(),null);
        assertThatThrownBy(() -> repository.complete(claim.analysis().id(),claim.token(),bad))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        var current=repository.find(claim.analysis().id()).orElseThrow();
        assertThat(current.status()).isEqualTo(PdfAnalysis.Status.PROCESSING);
        assertThat(current.candidates()).isEmpty();
    }

    @Test void 부분_완료는_명시적_재시도에서만_정상_후보_뒤에_추가한다() throws Exception {
        var candidate = success().candidates().get(0);
        var failed = new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.FAILED,"UNGROUNDED_CANDIDATE");
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,version,1,List.of(candidate),List.of(),null,List.of(failed)));
        var first = analyze(owner,upload,item);
        long id = first.get("id").asLong();
        assertThat(first.get("status").asString()).isEqualTo("PARTIAL");
        assertThat(first.at("/units/0/status").asString()).isEqualTo("FAILED");
        assertThat(analyze(owner,upload,item).get("attempts").asInt()).isEqualTo(1);
        verify(screener,times(1)).analyze(any(),anyString(),anyList());
        var additional = new PdfAnalysis.Candidate(item,1,"another source","another source",
                PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of());
        var completed = new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.SUCCEEDED,null);
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class))).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,List.of(candidate,additional),List.of(),null,List.of(completed)));
        var retry = mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("indicatorIds",List.of(item),"retry",true))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.attempts").value(2)).andExpect(jsonPath("$.candidates[0].ordinal").value(0))
                .andExpect(jsonPath("$.candidates[0].quote").value(candidate.quote()))
                .andExpect(jsonPath("$.candidates[1].ordinal").value(1)).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(retry).get("id").asLong()).isEqualTo(id);
        verify(screener).analyze(any(),anyString(),anyList(),argThat(resume ->
                resume.candidates().equals(List.of(candidate)) && resume.units().equals(List.of(failed))));
        assertThat(repository.find(id).orElseThrow().candidates()).containsExactly(candidate,additional);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNAPPLIED_REDACTION", "VISUAL_PAGE_COUNT_MISMATCH"})
    void 재시도_원본_오류와_기존_후보_교체는_이전_스냅샷을_보존한다(String sourceCode) throws Exception {
        var candidate = success().candidates().get(0);
        var failed = new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.FAILED,"UNGROUNDED_CANDIDATE");
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,version,1,List.of(candidate),List.of(),null,List.of(failed)));
        var first = analyze(owner,upload,item);
        long id = first.get("id").asLong();
        String request=json.writeValueAsString(java.util.Map.of("indicatorIds",List.of(item),"retry",true));
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class)))
                .thenReturn(result(PdfAnalysis.Status.INVALID_FILE,sourceCode));
        mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.errorCode").value(sourceCode))
                .andExpect(jsonPath("$.candidates[0].quote").value(candidate.quote()));
        var consultant = new ActorAuthenticationToken(
                Jwt.withTokenValue("test-reviewer").header("alg","none").subject(Long.toString(otherMember)).build(),
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_CONSULTANT")),
                new Actor(otherMember, MemberRole.CONSULTANT, null));
        mvc.perform(post("/api/v1/screenings/"+id+"/candidates/0/range-evidence").with(authentication(consultant))
                .contentType(MediaType.APPLICATION_JSON).content("{\"rangeOrdinals\":[0]}"))
                .andExpect(status().isNotFound());
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class)))
                .thenReturn(result(PdfAnalysis.Status.FAILED,"ANALYZER_UNAVAILABLE"));
        mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.errorCode").value(sourceCode));
        var changed = new PdfAnalysis.Candidate(item,1,"different source","different source",
                PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of());
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class))).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,List.of(changed),List.of(),null,
                    List.of(new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.SUCCEEDED,null))));
        mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.errorCode").value(sourceCode));
        assertThat(repository.find(id).orElseThrow().candidates()).containsExactly(candidate);
    }

    @Test void 범위_표현만_다른_재시도는_후보와_기존_승인을_유지하고_수치_변경은_거부한다() throws Exception {
        String quote="BOD 1.20 ~ 4.50 mg/L, 2024년";
        var range=new PdfAnalysis.VisualRange("BOD",new java.math.BigDecimal("1.20"),new java.math.BigDecimal("4.50"),
                "mg/L","2024년",1,List.of(0.1,0.2,0.3,0.4),PdfAnalysis.RangeStatus.OCR_MATCHED);
        var candidate=new PdfAnalysis.Candidate(item,1,quote,quote,PdfAnalysis.StatementKind.DOCUMENTED,
                "2024년",null,List.of(),PdfAnalysis.EvidenceType.OCR,List.of(),List.of(range),
                List.of(List.of(0.1,0.2,0.3,0.4)));
        var failed=new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.FAILED,"UNGROUNDED_CANDIDATE");
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,version,1,List.of(candidate),List.of(),null,List.of(failed)));
        var first=analyze(owner,upload,item);
        long id=first.get("id").asLong();
        String url="/api/v1/screenings/"+id+"/candidates/0/range-evidence";
        var consultant=new ActorAuthenticationToken(
                Jwt.withTokenValue("test-reviewer").header("alg","none").subject(Long.toString(otherMember)).build(),
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_CONSULTANT")),
                new Actor(otherMember,MemberRole.CONSULTANT,null));
        String approval=mvc.perform(post(url).with(authentication(consultant)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String request=json.writeValueAsString(java.util.Map.of("indicatorIds",List.of(item),"retry",true));
        var completed=new PdfAnalysis.AnalysisUnit(1,1,List.of(item),PdfAnalysis.UnitStatus.SUCCEEDED,null);
        String serialized=json.writeValueAsString(candidate);
        var altered=json.readValue(serialized.replace("\"lowerBound\":1.2","\"lowerBound\":1.3"),PdfAnalysis.Candidate.class);
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class))).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,List.of(altered),List.of(),null,List.of(completed)));
        mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.errorCode").value("INVALID_ANALYZER_OUTPUT"));
        assertThat(repository.find(id).orElseThrow().candidates()).containsExactly(candidate);

        var echoed=json.readValue(serialized.replace("\"lowerBound\":1.2","\"lowerBound\":\"1.2000\"")
                .replace("\"upperBound\":4.5","\"upperBound\":\"4.5000\""),PdfAnalysis.Candidate.class);
        var additional=success().candidates().get(0);
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class))).thenReturn(
                new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,List.of(echoed,additional),List.of(),null,List.of(completed)));
        mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.candidates[0].ordinal").value(0))
                .andExpect(jsonPath("$.candidates[0].quote").value(quote))
                .andExpect(jsonPath("$.candidates[1].ordinal").value(1));
        assertThat(repository.find(id).orElseThrow().candidates()).containsExactly(candidate,additional);
        mvc.perform(post(url).with(authentication(consultant)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isOk()).andExpect(content().json(approval));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=? AND pdf_range_details IS NOT NULL",
                Long.class,org)).isEqualTo(1);
    }

    @Test void 본문_범위_제안은_저장하지만_OCR_대조_없이_승인할_수_없다() throws Exception {
        var range=new PdfAnalysis.VisualRange("BOD",new java.math.BigDecimal("1.20"),new java.math.BigDecimal("4.50"),
                "mg/L",null,1,null,PdfAnalysis.RangeStatus.REVIEW_REQUIRED);
        var candidate=new PdfAnalysis.Candidate(item,1,"BOD 1.20~4.50 mg/L","BOD 1.20~4.50 mg/L",
                PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of(),PdfAnalysis.EvidenceType.TEXT,List.of(),List.of(range));
        var decoded=json.readValue(json.writeValueAsString(new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,
                List.of(candidate),List.of(),null)),PdfAnalysis.Result.class);
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(decoded);
        var response=analyze(owner,upload,item);
        long id=response.get("id").asLong();
        assertThat(response.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(response.at("/candidates/0/evidenceType").asString()).isEqualTo("TEXT");
        assertThat(response.at("/candidates/0/visualRanges/0/status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(repository.find(id).orElseThrow().candidates()).containsExactly(candidate);
        var consultant=new ActorAuthenticationToken(
                Jwt.withTokenValue("test-reviewer").header("alg","none").subject(Long.toString(otherMember)).build(),
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_CONSULTANT")),
                new Actor(otherMember,MemberRole.CONSULTANT,null));
        mvc.perform(post("/api/v1/screenings/"+id+"/candidates/0/range-evidence").with(authentication(consultant))
                .contentType(MediaType.APPLICATION_JSON).content("{\"rangeOrdinals\":[0]}"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans={false,true})
    void 범위_승인은_별도_보존하고_보고서_대표값과_충족은_기존_기업_입력으로_판정한다(boolean hasManual) throws Exception {
        if(hasManual) saveEvidence("0","mg/L");
        matchedRanges();
        long id=analyze(owner,upload,item).get("id").asLong();
        String url="/api/v1/screenings/"+id+"/candidates/0/range-evidence";
        String approval=mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var approved=json.readTree(approval);
        long evidenceId=approved.get("id").asLong();
        assertThat(approved.get("uploadId").asLong()).isEqualTo(upload);
        assertThat(approved.at("/details/analysisId").asLong()).isEqualTo(id);
        assertThat(approved.at("/details/ordinal").asInt()).isZero();
        assertThat(approved.at("/details/reviewedBy").asLong()).isEqualTo(otherMember);
        assertThat(approved.at("/details/ranges/0/metric").asString()).isEqualTo("BOD");
        mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isOk()).andExpect(content().json(approval));
        mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().json(approval));

        var rows=reportEvidence.evidenceOf(org,"TNFD");
        assertThat(rows).hasSize(hasManual?2:1);
        var range=rows.stream().filter(e -> e.originKey().equals("pdf-range:"+id+":0")).findFirst().orElseThrow();
        assertThat(range.valueNum()).isNull();
        assertThat(range.unit()).isNull();
        assertThat(range.valueText()).contains("BOD 1.2 ~ 4.5 mg/L");
        assertThat(range.verification()).isEqualTo("VERIFIED");
        assertThat(range.uploadId()).isEqualTo(upload);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=? AND pdf_range_details IS NOT NULL",
                Long.class,org)).isEqualTo(1);
        assertThat(repository.findRangeEvidence(org,id,0,null).orElseThrow().id()).isEqualTo(evidenceId);

        var response=json.readTree(mvc.perform(get("/api/v1/report/items").param("framework","TNFD")
                .with(authentication(owner))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode reported=null;
        for(int n=0;n<response.size();n++) if(response.get(n).get("id").asLong()==item) reported=response.get(n);
        assertThat(reported).isNotNull();
        assertThat(reported.get("status").asString()).isEqualTo(hasManual?"met":"unmet");
        if(hasManual) {
            assertThat(reported.at("/evidence/valueNum").decimalValue()).isEqualByComparingTo(java.math.BigDecimal.ZERO);
            assertThat(reported.at("/evidence/valueText").asString()).isEqualTo("0 mg/L");
            assertThat(reported.at("/evidence/unit").asString()).isEqualTo("mg/L");
            assertThat(reported.at("/evidence/sourceLabel").asString()).isEqualTo("기업 입력");
            assertThat(reported.at("/evidence/verification").asString()).isEqualTo("POTENTIAL");
            assertThat(rows.stream().filter(e -> e.originKey().equals("manual")).findFirst().orElseThrow().valueNum())
                    .isEqualByComparingTo(java.math.BigDecimal.ZERO);
        } else assertThat(reported.get("evidence").isNull()).isTrue();
    }

    // 범위 대조의 승인은 원문에 적힌 계획·미측정·미실시를 실적으로 바꾸지 않는다.
    @ParameterizedTest
    @EnumSource(PdfAnalysis.StatementKind.class)
    void 범위_승인과_회사_출처에_원문_성격_인용_기간_대상을_보존한다(PdfAnalysis.StatementKind kind) throws Exception {
        saveEvidence("0","mg/L");
        String description=switch(kind) {
            case PLANNED -> "측정 계획";
            case NOT_MEASURED -> "미측정 예상치";
            case NEGATIVE -> "미실시 조사안";
            case DOCUMENTED -> "측정 결과";
            case UNCLEAR -> "원문 성격 검토 필요";
        };
        String period="2024년 1분기 ~ 2025년 2분기";
        String scope="A 사업장";
        String quote=scope+" "+period+" "+description+" BOD 1.20 ~ 4.50 mg/L";
        var range=new PdfAnalysis.VisualRange("BOD",new java.math.BigDecimal("1.20"),new java.math.BigDecimal("4.50"),
                "mg/L",period,1,List.of(.1,.2,.3,.4),PdfAnalysis.RangeStatus.OCR_MATCHED);
        var candidate=new PdfAnalysis.Candidate(item,1,quote,quote,kind,period,scope,List.of(),
                PdfAnalysis.EvidenceType.OCR,List.of(),List.of(range),List.of(List.of(.1,.2,.3,.4)));
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(new PdfAnalysis.Result(
                PdfAnalysis.Status.SUCCEEDED,version,1,List.of(candidate),List.of(),null));
        long id=analyze(owner,upload,item).get("id").asLong();
        String url="/api/v1/screenings/"+id+"/candidates/0/range-evidence";
        String approval=mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.details.statementKind").value(kind.name()))
                .andExpect(jsonPath("$.details.quote").value(quote))
                .andExpect(jsonPath("$.details.period").value(period))
                .andExpect(jsonPath("$.details.scope").value(scope))
                .andReturn().getResponse().getContentAsString();
        long evidenceId=json.readTree(approval).get("id").asLong();
        var stored=repository.findRangeEvidence(org,id,0,null).orElseThrow();
        assertThat(stored.details().statementKind()).isEqualTo(kind);
        assertThat(stored.details().quote()).isEqualTo(quote);
        assertThat(stored.details().period()).isEqualTo(period);
        assertThat(stored.details().scope()).isEqualTo(scope);
        assertThat(stored.valueText()).contains(kind.name(),quote,period,scope,"BOD 1.2 ~ 4.5 mg/L");
        mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().json(approval));

        var criteria=new CompanyEvidenceReview.Criteria(java.time.LocalDate.of(2024,1,1),java.time.LocalDate.of(2025,12,31));
        var captured=companySources.capture(org,criteria,version).snapshot();
        var source=captured.sources().stream().filter(s -> s.ref().equals("evidence:"+evidenceId)).findFirst().orElseThrow();
        assertThat(source.state()).isEqualTo(kind.name());
        assertThat(source.verification()).isEqualTo("VERIFIED");
        assertThat(source.content()).contains(description,scope,period);
        var sourceDetails=json.readTree(source.content()).at("/evidence/pdf_range_details");
        assertThat(sourceDetails.get("statementKind").asString()).isEqualTo(kind.name());
        assertThat(sourceDetails.get("quote").asString()).isEqualTo(quote);
        assertThat(sourceDetails.get("period").asString()).isEqualTo(period);
        assertThat(sourceDetails.get("scope").asString()).isEqualTo(scope);
        assertThat(sourceDetails.at("/ranges/0/status").asString()).isEqualTo("OCR_MATCHED");
        var manual=captured.sources().stream().filter(s -> s.kind().equals("REGISTERED_EVIDENCE")
                && !s.ref().equals(source.ref())).findFirst().orElseThrow();
        assertThat(manual.state()).isEqualTo("DOCUMENTED");
        assertThat(json.readTree(manual.content()).at("/evidence/value_num").decimalValue())
                .isEqualByComparingTo(java.math.BigDecimal.ZERO);
        if(List.of(PdfAnalysis.StatementKind.PLANNED,PdfAnalysis.StatementKind.NOT_MEASURED,
                PdfAnalysis.StatementKind.NEGATIVE).contains(kind)) {
            var request=new CompanyEvidenceReview.Request("2024-01-01","2025-12-31",List.of(
                    new CompanyEvidenceReview.ReviewItem(repository.find(id).orElseThrow().indicators().get(0),
                            "corp",null,null,List.of(source))),true);
            var response=new CompanyEvidenceReview.Result(List.of(new CompanyEvidenceReview.Finding(item,null,
                    CompanyEvidenceReview.Assessment.SUPPORT_FOUND,"실측으로 보려는 잘못된 응답",List.of(),List.of(source.ref()),null)),null);
            assertThat(CompanyReviewRules.validate(request,response).get(0).assessment())
                    .isEqualTo(CompanyEvidenceReview.Assessment.UNCLEAR);
        }
        String report=mvc.perform(get("/api/v1/report/items").param("framework","TNFD").with(authentication(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var reportItems=json.readTree(report);
        int reported=0;
        for(int n=0;n<reportItems.size();n++) if(reportItems.get(n).get("id").asLong()==item) {
            reported++;
            assertThat(reportItems.get(n).get("status").asString()).isEqualTo("met");
            assertThat(reportItems.get(n).at("/evidence/valueNum").decimalValue()).isEqualByComparingTo(java.math.BigDecimal.ZERO);
            assertThat(reportItems.get(n).at("/evidence/sourceLabel").asString()).isEqualTo("기업 입력");
        }
        assertThat(reported).isEqualTo(1);
    }

    @Test void 과거_범위_상세의_원문_메타데이터가_없어도_조회하고_회사에는_불명확으로_전달한다() throws Exception {
        matchedRanges();
        long id=analyze(owner,upload,item).get("id").asLong();
        String url="/api/v1/screenings/"+id+"/candidates/0/range-evidence";
        String approval=mvc.perform(post(url).with(authentication(consultant())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long evidenceId=json.readTree(approval).get("id").asLong();
        jdbc.update("""
                UPDATE evidence SET pdf_range_details=pdf_range_details-'statementKind'-'quote'-'period'-'scope',
                  value_text='BOD 1.2 ~ 4.5 mg/L' WHERE id=?
                """,evidenceId);
        String legacy=jdbc.queryForObject("SELECT pdf_range_details::text FROM evidence WHERE id=?",String.class,evidenceId);
        mvc.perform(get(url).with(authentication(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(evidenceId))
                .andExpect(jsonPath("$.details.statementKind").value("UNCLEAR"))
                .andExpect(jsonPath("$.details.quote").value(nullValue()))
                .andExpect(jsonPath("$.details.period").value(nullValue()))
                .andExpect(jsonPath("$.details.scope").value(nullValue()));
        var stored=repository.findRangeEvidence(org,id,0,null).orElseThrow();
        assertThat(stored.details().statementKind()).isEqualTo(PdfAnalysis.StatementKind.UNCLEAR);
        assertThat(stored.details().quote()).isNull();
        assertThat(stored.details().ranges()).hasSize(1);
        var criteria=new CompanyEvidenceReview.Criteria(java.time.LocalDate.of(2024,1,1),java.time.LocalDate.of(2025,12,31));
        var captured=companySources.capture(org,criteria,version).snapshot();
        var source=captured.sources().stream().filter(s -> s.ref().equals("evidence:"+evidenceId)).findFirst().orElseThrow();
        assertThat(source.state()).isEqualTo("UNCLEAR");
        assertThat(source.content()).contains("BOD 1.2 ~ 4.5 mg/L");
        assertThat(jdbc.queryForObject("SELECT pdf_range_details::text FROM evidence WHERE id=?",String.class,evidenceId)).isEqualTo(legacy);
    }

    @Test void 분석_중_원본이_바뀌면_후보를_저장하지_않는다() throws Exception {
        when(screener.analyze(any(),anyString(),anyList())).thenAnswer(inv -> {
            Files.writeString(file,"%PDF-1.7 changed during extraction");
            return success();
        });
        var response=analyze(owner,upload,item);
        assertThat(response.get("status").asString()).isEqualTo("INVALID_FILE");
        assertThat(response.get("errorCode").asString()).isEqualTo("FILE_UNAVAILABLE");
        assertThat(response.get("candidates").size()).isZero();
        assertThat(repository.find(response.get("id").asLong()).orElseThrow().candidates()).isEmpty();
    }

    private PdfAnalysisRepository.Claim claim(String hash) {
        return repository.claim(upload,org,member,hash,"fixture-sha",version,
                List.of(new PdfAnalysis.Definition(item,"TNFD","TEST","synthetic item","requirements","number",false)));
    }
    private PdfAnalysis.Candidate matchedRanges() {
        var range=new PdfAnalysis.VisualRange("BOD",new java.math.BigDecimal("1.20"),new java.math.BigDecimal("4.50"),
                "mg/L","2024년 1분기 ~ 2025년 2분기",1,List.of(0.1,0.2,0.3,0.4),PdfAnalysis.RangeStatus.OCR_MATCHED);
        var candidate=new PdfAnalysis.Candidate(item,1,"BOD 1.20~4.50 mg/L","BOD 1.20~4.50 mg/L",
                PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of(),PdfAnalysis.EvidenceType.OCR,List.of(),List.of(range),
                List.of(List.of(0.1,0.2,0.3,0.4)));
        when(screener.analyze(any(),anyString(),anyList())).thenReturn(new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,
                version,1,List.of(candidate),List.of(),null));
        return candidate;
    }
    private ActorAuthenticationToken consultant() {
        return new ActorAuthenticationToken(Jwt.withTokenValue("reviewer").header("alg","none").subject(Long.toString(otherMember)).build(),
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_CONSULTANT")),
                new Actor(otherMember,MemberRole.CONSULTANT,null));
    }
    private PdfAnalysis.Result success() {
        var measurements=List.of(new PdfAnalysis.Measurement("65600 m³","wastewater","65600","m³","2026 Jan-Sep","Site X",PdfAnalysis.MeasurementKind.ACTUAL,"sum"),
                new PdfAnalysis.Measurement("18 mg/L","COD","18","mg/L","2026 Jan-Sep","Site X",PdfAnalysis.MeasurementKind.ACTUAL,"mean"),
                new PdfAnalysis.Measurement("23 °C","temperature","23","°C","2026 Jan-Sep","Site X",PdfAnalysis.MeasurementKind.ACTUAL,"mean"));
        return new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,List.of(
                new PdfAnalysis.Candidate(item,1,"original table","original table",PdfAnalysis.StatementKind.DOCUMENTED,
                        "2026 Jan-Sep","Site X",measurements)),List.of(),null);
    }
    private PdfAnalysis.Result result(PdfAnalysis.Status state,String code) {
        return new PdfAnalysis.Result(state,version,0,List.of(),List.of(),code);
    }
    private JsonNode analyze(ActorAuthenticationToken actor,long fileId,long... ids) throws Exception {
        String content=mvc.perform(post("/api/v1/uploads/"+fileId+"/screenings").with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON).content(body(ids)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(content);
    }
    private String body(long... ids) { return json.writeValueAsString(java.util.Map.of("indicatorIds",ids)); }
    private void saveEvidence(String value,String unit) throws Exception {
        mvc.perform(put("/api/v1/report/items/"+item+"/evidence").with(authentication(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"valueNum\":"+value+",\"unit\":\""+unit+"\",\"uploadId\":"+upload+"}")).andExpect(status().isOk());
    }
    private long organization() {
        return jdbc.queryForObject("INSERT INTO organization(name,plan,contract_status) VALUES(?,'FREE','ACTIVE') RETURNING id",
                Long.class,"pdf135-"+UUID.randomUUID());
    }
    private ActorAuthenticationToken token(long user, long organization) {
        var jwt=Jwt.withTokenValue("pdf135-test-"+user)
                .header("alg","none").subject(Long.toString(user)).build();
        return new ActorAuthenticationToken(jwt,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_CORP")),
                new Actor(user,MemberRole.CORP,organization));
    }
    private long member(long orgId) {
        return jdbc.queryForObject("INSERT INTO member(org_id,email,password_hash,name,role,status) VALUES(?,?,'x','synthetic','CORP','ACTIVE') RETURNING id",
                Long.class,orgId,UUID.randomUUID()+"@example.test");
    }
    private long item(String type) {
        return jdbc.queryForObject("""
                INSERT INTO indicator(framework_code,code,name,evidence_rule,input_type,sort,active,site_scoped)
                VALUES('TNFD',?,'synthetic item','corp',?,9999,true,false) RETURNING id
                """,Long.class,"PDF135-"+UUID.randomUUID().toString().substring(0,8),type);
    }
}
