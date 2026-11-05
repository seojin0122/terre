package kr.terre.domain.evidence.presentation;

import static org.hamcrest.Matchers.nullValue;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import kr.terre.domain.evidence.model.*;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.*;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Tag("integration") @SpringBootTest @AutoConfigureMockMvc
class CompanyReviewIntegrationTest {
    @TempDir static Path dir;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) { r.add("terre.upload-dir",()->dir.toString()); }
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CompanyReviewRepository reviews;
    @Autowired CompanyEvidenceSources sources;
    @MockitoBean PdfScreener screener;
    @MockitoBean CompanyEvidenceAnalyzer analyzer;
    @MockitoBean(name="companyReviewExecutor") Executor executor;
    private long org,other,member,item,upload;
    private String framework,region,industry;
    private Path file;
    /** 저장소 키. 실제 저장 모양과 같게 "<기업번호>/<이름>" 으로 둔다(절대경로는 저장소가 거절한다) */
    private String key() { return org+"/"+file.getFileName(); }
    private ActorAuthenticationToken staff,owner,outsider;
    private final Criteria criteria=new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31));
    @BeforeEach void setup() throws Exception {
        org=org();other=org();
        member=jdbc.queryForObject("INSERT INTO member(org_id,email,password_hash,name,role,status) VALUES(?,?,'x','synthetic','CORP','ACTIVE') RETURNING id",Long.class,org,UUID.randomUUID()+"@example.test");
        staff=token(MemberRole.CONSULTANT,null);owner=token(MemberRole.CORP,org);outsider=token(MemberRole.CORP,other);
        framework="T"+UUID.randomUUID().toString().substring(0,8);
        jdbc.update("INSERT INTO framework(code,name,sort) VALUES(?,'synthetic',999)",framework);
        jdbc.update("INSERT INTO org_framework VALUES(?,?)",org,framework);
        item=item("A",false);
        Files.createDirectories(dir.resolve(String.valueOf(org)));
        file=dir.resolve(String.valueOf(org)).resolve(UUID.randomUUID()+".pdf");Files.writeString(file,"%PDF-1.7 synthetic");
        upload=jdbc.queryForObject("INSERT INTO upload(org_id,file_name,storage_path,uploaded_at,uploaded_by) VALUES(?,'report.pdf',?,now(),?) RETURNING id",Long.class,org,key(),member);
        when(screener.version()).thenReturn("gms-responses:gpt-6-luna:pdf-evidence-v3");
        when(screener.analyze(any(),anyString(),anyList())).thenAnswer(inv -> {
            List<PdfAnalysis.Definition> definitions=inv.getArgument(2);
            return new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,screener.version(),1,definitions.stream().map(d ->
                    new PdfAnalysis.Candidate(d.id(),1,"registered text","registered text",PdfAnalysis.StatementKind.DOCUMENTED,"2026","company",List.of())).toList(),List.of(),null);
        });
        doAnswer(inv -> {
            Request req=inv.getArgument(0);
            return new Result(req.items().stream().map(i -> new Finding(i.indicator().id(),i.siteId(),Assessment.PARTIAL,"기간 확인 필요",
                    List.of("전체 기간"),List.of(i.sources().get(i.sources().size()-1).ref()),new SuggestedTask(TaskKind.COMPLETE_PERIOD,"기간 보완","연간 자료를 확인해 주세요.",Priority.MEDIUM))).toList(),null);
        }).when(analyzer).review(any());
        doAnswer(inv -> { ((Runnable)inv.getArgument(0)).run();return null; }).when(executor).execute(any());
    }
    @AfterEach void cleanup() throws Exception {
        jdbc.update("DELETE FROM company_evidence_review WHERE org_id IN (?,?)",org,other);
        jdbc.update("DELETE FROM pdf_analysis WHERE org_id IN (?,?)",org,other);
        jdbc.update("DELETE FROM evidence WHERE org_id IN (?,?)",org,other);
        jdbc.update("DELETE FROM indicator_explanation WHERE org_id=?",org);
        jdbc.update("DELETE FROM report_snapshot WHERE org_id=?",org);
        jdbc.update("DELETE FROM assessment WHERE site_id IN (SELECT id FROM site WHERE org_id=?)",org);
        jdbc.update("DELETE FROM species_candidate WHERE project_id IN (SELECT id FROM customer_project WHERE org_id=?)",org);
        jdbc.update("DELETE FROM monitoring_value WHERE kpi_id IN (SELECT k.id FROM monitoring_kpi k JOIN customer_project p ON p.id=k.project_id WHERE p.org_id=?)",org);
        jdbc.update("DELETE FROM monitoring_kpi WHERE project_id IN (SELECT id FROM customer_project WHERE org_id=?)",org);
        jdbc.update("DELETE FROM customer_project WHERE org_id=?",org);
        jdbc.update("DELETE FROM survey_summary WHERE material_id IN (SELECT id FROM site_material WHERE org_id=?)",org);
        jdbc.update("DELETE FROM site_material WHERE org_id=?",org);
        jdbc.update("DELETE FROM upload WHERE org_id=?",org);
        jdbc.update("DELETE FROM site WHERE org_id IN (?,?)",org,other);
        if(region!=null) jdbc.update("DELETE FROM admin_region WHERE code=?",region);
        if(industry!=null) jdbc.update("DELETE FROM industry WHERE code=?",industry);
        jdbc.update("DELETE FROM indicator WHERE framework_code=?",framework);
        jdbc.update("DELETE FROM org_framework WHERE org_id=?",org);
        jdbc.update("DELETE FROM framework WHERE code=?",framework);
        jdbc.update("DELETE FROM member WHERE id=?",member);
        jdbc.update("DELETE FROM organization WHERE id IN (?,?)",org,other);
        Files.deleteIfExists(file);
    }
    @Test void 전체_자료_결과와_작업_출처를_저장하고_재조회한다() throws Exception {
        var result=start(false);
        assertThat(result.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(result.at("/findings/0/task/suggested").asBoolean()).isTrue();
        assertThat(result.at("/findings/0/sourceRefs/0").asString()).startsWith("pdf:UPLOAD:");
        assertThat(result.get("requiresHumanReview").asBoolean()).isTrue();
        assertThat(result.toString()).doesNotContain(dir.toString());
        mvc.perform(get("/api/v1/evidence-reviews/"+result.get("id").asLong()).with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.sourceChanged").value(false));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isZero();
    }
    @Test void 재실행은_같은_결과를_반환하고_자료_변경은_새_검토다() throws Exception {
        var a=start(false);var b=start(false);
        assertThat(a.get("id").asLong()).isEqualTo(b.get("id").asLong());
        verify(screener,times(1)).analyze(any(),anyString(),anyList());
        Files.writeString(file,"%PDF-1.7 changed");
        mvc.perform(get("/api/v1/evidence-reviews/"+a.get("id").asLong()).with(authentication(staff)))
                .andExpect(jsonPath("$.sourceChanged").value(true));
        assertThat(start(false).get("id").asLong()).isNotEqualTo(a.get("id").asLong());
    }
    @Test void 기업은_시작할_수_없고_다른_기업은_조회할_수_없다() throws Exception {
        var result=start(false);long id=result.get("id").asLong();
        mvc.perform(post(url()).with(authentication(owner)).contentType(MediaType.APPLICATION_JSON).content(body(false))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/evidence-reviews/"+id).with(authentication(outsider))).andExpect(status().isNotFound());
        mvc.perform(get(url()).with(authentication(outsider))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/evidence-reviews/"+id)).andExpect(status().isUnauthorized());
    }
    @Test void 기간과_선택_기준이_없으면_거부한다() throws Exception {
        mvc.perform(post(url()).with(authentication(staff)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"periodStart\":\"2026-12-31\",\"periodEnd\":\"2026-01-01\"}")).andExpect(status().isBadRequest());
        jdbc.update("DELETE FROM org_framework WHERE org_id=?",org);
        mvc.perform(post(url()).with(authentication(staff)).contentType(MediaType.APPLICATION_JSON).content(body(false))).andExpect(status().isBadRequest());
    }
    @Test void 미지원_파일은_종합_완료가_아니고_재시도도_완료_문서는_재사용한다() throws Exception {
        jdbc.update("INSERT INTO upload(org_id,file_name,storage_path,uploaded_at,uploaded_by) VALUES(?,'manual.xlsx',?,now(),?)",org,key(),member);
        var a=start(false);
        assertThat(a.get("status").asString()).isEqualTo("PARTIAL");
        assertThat(a.get("coverageComplete").asBoolean()).isFalse();
        var b=start(true);
        assertThat(a.get("id").asLong()).isEqualTo(b.get("id").asLong());
        assertThat(b.get("attempts").asInt()).isEqualTo(2);
        verify(screener,times(1)).analyze(any(),anyString(),anyList());
    }
    @Test void 같은_입력_동시_요청은_한번만_확보하고_만료_토큰은_저장할_수_없다() {
        var input=sources.capture(org,criteria,screener.version()+":company-review-v3");
        var a=reviews.claim(org,member,input,false);var b=reviews.claim(org,member,input,false);
        assertThat(a.acquired()).isTrue();assertThat(b.acquired()).isFalse();
        jdbc.update("UPDATE company_evidence_review SET lease_until=now()-interval '1 second' WHERE id=?",a.review().id());
        assertThat(reviews.checkpoint(a.review().id(),a.token(),Phase.REVIEW,List.of(),List.of(),List.of())).isFalse();
        var c=reviews.claim(org,member,input,false);
        assertThat(c.acquired()).isTrue();
        assertThat(reviews.checkpoint(a.review().id(),a.token(),Phase.REVIEW,List.of(),List.of(),List.of())).isFalse();
    }
    @Test void 다른_입력_검토는_현재_실행중일_때_거부한다() throws Exception {
        doNothing().when(executor).execute(any());
        assertThat(start(false).get("status").asString()).isEqualTo("PROCESSING");
        Files.writeString(file,"%PDF-1.7 changed");
        mvc.perform(post(url()).with(authentication(staff)).contentType(MediaType.APPLICATION_JSON).content(body(false))).andExpect(status().isConflict());
    }
    @Test void 기존_설명과_계획을_보존하고_자료없음_제안을_교정한다() throws Exception {
        jdbc.update("INSERT INTO indicator_explanation(org_id,indicator_id,kind,reason,plan,updated_at) VALUES(?,?,'NOT_MEASURABLE','미측정','2027 계획',now())",org,item);
        doAnswer(inv -> {
            Request req=inv.getArgument(0);
            return new Result(req.items().stream().map(i -> new Finding(i.indicator().id(),i.siteId(),Assessment.NOT_FOUND,"없음",List.of(),List.of(),null)).toList(),null);
        }).when(analyzer).review(any());
        var result=start(false);
        assertThat(result.at("/findings/0/assessment").asString()).isEqualTo("UNCLEAR");
        assertThat(result.at("/findings/0/task/kind").asString()).isEqualTo("VERIFY_EVIDENCE");
        assertThat(jdbc.queryForObject("SELECT plan FROM indicator_explanation WHERE org_id=?",String.class,org)).isEqualTo("2027 계획");
    }
    @Test void 외부_분석이_없는_출처를_반환하면_부분실패로_남긴다() throws Exception {
        doReturn(new Result(List.of(new Finding(item,null,Assessment.SUPPORT_FOUND,"wrong",List.of(),List.of("foreign"),null)),null)).when(analyzer).review(any());
        var result=start(false);
        assertThat(result.get("status").asString()).isEqualTo("PARTIAL");
        assertThat(result.at("/findings/0/assessment").asString()).isEqualTo("UNCLEAR");
    }
    @Test void 백개_초과_항목을_모두_분석하고_20개씩_종합한다() throws Exception {
        for(int n=0;n<100;n++) item("B"+n,false);
        var result=start(false);
        assertThat(result.get("findings").size()).isEqualTo(101);
        verify(screener,times(2)).analyze(any(),anyString(),anyList());
        verify(analyzer,times(6)).review(any());
    }
    @Test void 사업장별_항목은_각_사업장과_연결하고_미등록이면_범위확인이다() throws Exception {
        jdbc.update("UPDATE indicator SET site_scoped=true WHERE id=?",item);
        var first=start(false);
        assertThat(first.at("/findings/0/task/kind").asString()).isEqualTo("CONFIRM_SCOPE");
        jdbc.update("INSERT INTO site(org_id,name,geom) VALUES(?,'A',ST_SetSRID(ST_Point(127,37),4326)),(?,'B',ST_SetSRID(ST_Point(128,37),4326))",org,org);
        var second=start(false);
        assertThat(second.get("findings").size()).isEqualTo(2);
        assertThat(second.at("/findings/0/siteId").asLong()).isNotEqualTo(second.at("/findings/1/siteId").asLong());
    }
    @Test void 페이지_미리보기는_원본_권한과_범위를_지킨다() throws Exception {
        when(screener.renderPage(any(),anyString(),eq(1),anyString())).thenReturn(java.util.Optional.of(new byte[]{(byte)0xff,(byte)0xd8}));
        var result=start(false);long id=result.get("id").asLong();
        String path="/api/v1/evidence-reviews/"+id+"/documents/UPLOAD/"+upload+"/pages/1";
        mvc.perform(get(path).with(authentication(owner))).andExpect(status().isOk()).andExpect(content().contentType("image/jpeg")).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get(path).with(authentication(outsider))).andExpect(status().isNotFound());
        mvc.perform(get(path.replace("/pages/1","/pages/0")).with(authentication(owner))).andExpect(status().isBadRequest());
        Files.writeString(file,"%PDF-1.7 later file");
        mvc.perform(get(path).with(authentication(owner))).andExpect(status().isNotFound());
    }
    @Test void 회사_종합_재시도는_부분_완료_PDF의_실패_단위를_다시_실행한다() throws Exception {
        doAnswer(inv -> {
            List<PdfAnalysis.Definition> definitions=inv.getArgument(2);
            var candidate=new PdfAnalysis.Candidate(definitions.get(0).id(),1,"source","source",
                    PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of());
            return new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,screener.version(),1,List.of(candidate),List.of(),null,
                    List.of(new PdfAnalysis.AnalysisUnit(1,1,definitions.stream().map(PdfAnalysis.Definition::id).toList(),
                        PdfAnalysis.UnitStatus.FAILED,"UNGROUNDED_CANDIDATE")));
        }).when(screener).analyze(any(),anyString(),anyList());
        assertThat(start(false).get("status").asString()).isEqualTo("PARTIAL");
        when(screener.analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class))).thenAnswer(inv -> {
            PdfAnalysis.Resume resume=inv.getArgument(3);
            return new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,screener.version(),1,resume.candidates(),List.of(),null,
                    resume.units().stream().map(u -> new PdfAnalysis.AnalysisUnit(u.firstPage(),u.lastPage(),u.indicatorIds(),
                        PdfAnalysis.UnitStatus.SUCCEEDED,null)).toList());
        });
        assertThat(start(true).get("status").asString()).isEqualTo("SUCCEEDED");
        verify(screener,times(1)).analyze(any(),anyString(),anyList());
        verify(screener,times(1)).analyze(any(),anyString(),anyList(),any(PdfAnalysis.Resume.class));
    }

    @Test void 재시도_생략과_null은_기본값_false로_받는다() throws Exception {
        String omitted="{\"periodStart\":\"2026-01-01\",\"periodEnd\":\"2026-12-31\"}";
        mvc.perform(post(url()).with(authentication(staff)).contentType(MediaType.APPLICATION_JSON).content(omitted)).andExpect(status().isOk());
        mvc.perform(post(url()).with(authentication(staff)).contentType(MediaType.APPLICATION_JSON)
                .content(omitted.replace("}",",\"retry\":null}"))).andExpect(status().isOk());
        verify(screener,times(1)).analyze(any(),anyString(),anyList());
    }
    @Test void 입력_한도를_넘어도_저장된_결과와_원문을_읽을_수_있다() throws Exception {
        when(screener.renderPage(any(),anyString(),eq(1),anyString())).thenReturn(java.util.Optional.of(new byte[]{(byte)0xff,(byte)0xd8}));
        var original=start(false);
        long id=original.get("id").asLong();
        var previous=reviews.find(id).orElseThrow();
        jdbc.update("""
                INSERT INTO report_snapshot(org_id,framework_code,format,status,data)
                VALUES(?,?,'PDF','DONE',jsonb_build_object('synthetic',repeat('x',9000000)))
                """,org,framework);
        mvc.perform(get("/api/v1/evidence-reviews/"+id).with(authentication(staff)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sourceChanged").value(true))
                .andExpect(jsonPath("$.coverageComplete").value(false)).andExpect(jsonPath("$.status").value("SUCCEEDED"));
        mvc.perform(get(url()).with(authentication(staff))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].sources").doesNotExist());
        mvc.perform(get("/api/v1/evidence-reviews/"+id+"/documents/UPLOAD/"+upload+"/pages/1").with(authentication(owner)))
                .andExpect(status().isOk());
        mvc.perform(post(url()).with(authentication(staff)).contentType(MediaType.APPLICATION_JSON).content(body(false)))
                .andExpect(status().isBadRequest());
        assertThat(reviews.find(id).orElseThrow()).isEqualTo(previous);
    }

    @Test void 큰_검토_묶음은_나눠서_모든_항목의_결과를_남긴다() throws Exception {
        for(int n=0;n<19;n++) item("C"+n,false);
        for(int n=0;n<3;n++) {
            long indicator=n==0?item:jdbc.queryForObject("SELECT id FROM indicator WHERE framework_code=? AND code=?",
                    Long.class,framework,"C"+(n-1));
            jdbc.update("""
                    INSERT INTO evidence(org_id,indicator_id,value_text,source_kind,confidence,verification,class,updated_at,origin_key)
                    VALUES(?,?,repeat('x',4500),'MANUAL','HIGH','PREDICTED','CORP_INPUT',now(),'manual')
                    """,org,indicator);
        }
        var accepted=new java.util.HashSet<Long>();
        var rejected=new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(inv -> {
            Request req=inv.getArgument(0);
            if(json.writeValueAsString(req).length()>180000) {
                rejected.incrementAndGet();return new Result(List.of(),"REVIEW_CONTEXT_LIMIT");
            }
            return new Result(req.items().stream().map(i -> {
                assertThat(accepted.add(i.indicator().id())).isTrue();
                return new Finding(i.indicator().id(),i.siteId(),Assessment.SUPPORT_FOUND,"확인할 자료가 있습니다.",
                        List.of(),List.of(i.sources().get(0).ref()),null);
            }).toList(),null);
        }).when(analyzer).review(any());
        var result=start(false);
        assertThat(rejected.get()).isPositive();
        assertThat(accepted).hasSize(20);
        assertThat(result.get("findings").size()).isEqualTo(20);
        assertThat(result.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(result.get("issues").size()).isZero();
    }

    @Test void 출처_595개도_조각별_대조와_종합후_원래_출처로_조회하고_기존_근거는_보존한다() throws Exception {
        sourceRows(595);
        var seen=new java.util.HashSet<String>();
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        chunkAnalyzer(seen,calls,new java.util.concurrent.atomic.AtomicBoolean(false));
        var result=start(false);
        assertThat(result.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(calls.get()).isGreaterThan(2);
        assertThat(seen.stream().filter(s -> s.startsWith("evidence:")).count()).isEqualTo(595);
        assertThat(result.at("/findings/0/sourceRefs").size()).isPositive();
        var catalog=new java.util.HashSet<String>();
        result.get("sources").forEach(s -> catalog.add(s.get("ref").asString()));
        result.get("findings").forEach(f -> f.get("sourceRefs").forEach(ref -> assertThat(catalog).contains(ref.asString())));
        assertThat(result.get("sources").toString()).doesNotContain("DERIVED_REVIEW");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isEqualTo(595);
    }

    @Test void 출처_조각_실패는_자료요청을_확정하지_않고_같은_실행을_재시도한다() throws Exception {
        sourceRows(595);
        var seen=new java.util.HashSet<String>();
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        var fail=new java.util.concurrent.atomic.AtomicBoolean(true);
        chunkAnalyzer(seen,calls,fail);
        var first=start(false);
        assertThat(first.get("status").asString()).isEqualTo("PARTIAL");
        assertThat(first.at("/findings/0/task/kind").asString()).isEqualTo("UPDATE_ANALYSIS");
        assertThat(first.at("/findings/0/assessment").asString()).isIn("PARTIAL","UNCLEAR");
        fail.set(false);
        var retry=start(true);
        assertThat(retry.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertThat(retry.get("attempts").asInt()).isEqualTo(2);
        assertThat(retry.get("status").asString()).isEqualTo("SUCCEEDED");
        verify(screener,times(1)).analyze(any(),anyString(),anyList());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isEqualTo(595);
    }

    private void sourceRows(int count) {
        jdbc.batchUpdate("""
                INSERT INTO evidence(org_id,indicator_id,value_text,source_kind,confidence,verification,class,updated_at,origin_key)
                VALUES(?,?,?,'MANUAL','HIGH','PREDICTED','CORP_INPUT',now(),?)
                """,java.util.stream.IntStream.range(0,count).mapToObj(n -> new Object[]{org,item,"registered source "+n,"synthetic:"+n}).toList());
    }

    private void chunkAnalyzer(java.util.Set<String> seen,java.util.concurrent.atomic.AtomicInteger calls,
            java.util.concurrent.atomic.AtomicBoolean fail) {
        doAnswer(inv -> {
            Request req=inv.getArgument(0);
            calls.incrementAndGet();
            var target=req.items().get(0);
            boolean derived=target.sources().get(0).kind().equals("DERIVED_REVIEW");
            if(!derived && fail.getAndSet(false)) return new Result(List.of(),"REVIEW_TIMEOUT");
            if(!derived) target.sources().forEach(s -> seen.add(s.ref()));
            var refs=derived?target.sources().stream().map(Source::ref).distinct().toList():List.of(target.sources().get(0).ref());
            return new Result(List.of(new Finding(target.indicator().id(),target.siteId(),derived?Assessment.SUPPORT_FOUND:Assessment.PARTIAL,
                    "원문 대조 자료 발견",List.of(),refs,derived?null:new SuggestedTask(TaskKind.VERIFY_EVIDENCE,
                    "기존 자료 확인","원문을 확인해 주세요.",Priority.MEDIUM))),null);
        }).when(analyzer).review(any());
    }

    @Test void 진행_조회는_신규_자료를_재수집하지_않는다() throws Exception {
        doNothing().when(executor).execute(any());
        long id=start(false).get("id").asLong();
        jdbc.update("""
                INSERT INTO report_snapshot(org_id,framework_code,format,status,data)
                VALUES(?,?,'PDF','DONE',jsonb_build_object('synthetic',repeat('x',9000000)))
                """,org,framework);
        mvc.perform(get("/api/v1/evidence-reviews/"+id).with(authentication(staff)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PROCESSING"))
                .andExpect(jsonPath("$.sourceChanged").value(nullValue()));
    }
    @Test void 실행_여유가_없으면_실패로_남겨_같은_입력으로_재시도한다() throws Exception {
        doThrow(new java.util.concurrent.RejectedExecutionException()).when(executor).execute(any());
        mvc.perform(post(url()).with(authentication(staff)).contentType(MediaType.APPLICATION_JSON).content(body(false))).andExpect(status().isServiceUnavailable());
        var failed=reviews.list(org).get(0);
        assertThat(failed.status()).isEqualTo(Status.FAILED);
        assertThat(failed.errorCode()).isEqualTo("REVIEW_QUEUE_FULL");
        doAnswer(inv -> { ((Runnable)inv.getArgument(0)).run();return null; }).when(executor).execute(any());
        assertThat(start(false).get("id").asLong()).isEqualTo(failed.id());
    }
    @Test void 기업입력_분류라도_실제_기존_근거가_있으면_자료로_읽는다() {
        jdbc.update("""
                INSERT INTO evidence(org_id,indicator_id,value_text,source_kind,confidence,verification,class,updated_at,origin_key)
                VALUES(?,?,'기존 승인 문서','MANUAL','HIGH','PREDICTED','CORP_INPUT',now(),'manual'),
                      (?,?,'다른 회사 비공개','MANUAL','HIGH','PREDICTED','CORP_INPUT',now(),'manual')
                """,org,item,other,item);
        var input=sources.capture(org,criteria,"v");
        assertThat(input.snapshot().sources()).hasSize(1);
        assertThat(input.snapshot().sources().get(0).state()).isEqualTo("DOCUMENTED");
        assertThat(input.snapshot().sources().get(0).content()).contains("기존 승인 문서").doesNotContain("다른 회사 비공개");
    }
    @Test void 프로젝트_문서는_중복경로를_묶고_소속과_파일경계를_확인한다() throws Exception {
        long project=project();
        for(int n=0;n<2;n++) jdbc.update("""
                INSERT INTO species_candidate(region_code,project_id,species_name,source_kind,source_label,source_ref,file_path,status)
                VALUES(?,?,?,'DOCUMENT','test','p.1',?,'UNREVIEWED')
                """,region,project,"합성 종"+n,key());
        var input=sources.capture(org,criteria,"v");
        var docs=input.snapshot().documents().stream().filter(d -> d.kind()==DocumentKind.PROJECT_DOCUMENT).toList();
        assertThat(docs).hasSize(1);
        var opened=sources.open(org,docs.get(0));
        assertThat(opened).isPresent();
        assertThat(opened.get().path()).isEqualTo(file.toRealPath());
        assertThat(sources.open(other,docs.get(0))).isEmpty();
        jdbc.update("UPDATE species_candidate SET file_path=? WHERE project_id=?","../outside.pdf",project);
        assertThat(sources.open(org,docs.get(0))).isEmpty();
    }
    @Test void 진단_없이도_사업장별_등록값을_전달하고_변경_뒤_기존_출처를_보존한다() throws Exception {
        project();
        industry="TEST135-"+UUID.randomUUID().toString().substring(0,8);
        jdbc.update("INSERT INTO industry(code,name,scheme) VALUES(?,'Registered industry','KSIC')",industry);
        jdbc.update("UPDATE indicator SET evidence_rule='site' WHERE id=?",item);
        long mapItem=item("MAP",false);
        jdbc.update("UPDATE indicator SET evidence_rule='map' WHERE id=?",mapItem);
        long a=jdbc.queryForObject("""
                INSERT INTO site(org_id,name,geom,region_code,industry_code,area_ha,boundary,process_text,scale_text,material_text)
                VALUES(?,'Plant A',ST_SetSRID(ST_Point(127,37),4326),?,?,12.5,
                       ST_GeomFromText('MULTIPOLYGON(((127 37,128 37,128 38,127 37)))',4326),
                       'PROCESS_A','SCALE_A','MATERIAL_A') RETURNING id
                """,Long.class,org,region,industry);
        long b=jdbc.queryForObject("""
                INSERT INTO site(org_id,name,geom,process_text,scale_text)
                VALUES(?,'Plant B',ST_SetSRID(ST_Point(129,36),4326),'PROCESS_B',?) RETURNING id
                """,Long.class,org," \t\n");
        jdbc.update("""
                INSERT INTO site(org_id,name,geom,process_text,deleted_at)
                VALUES(?,'Deleted',ST_SetSRID(ST_Point(127,37),4326),'DELETED_PROCESS',now()),
                      (?,'Foreign',ST_SetSRID(ST_Point(127,37),4326),'FOREIGN_PROCESS',null)
                """,org,other);
        var captured=sources.capture(org,criteria,"test").snapshot();
        assertThat(captured.sites()).extracting(Site::id).containsExactly(a,b);
        assertThat(captured.sources()).extracting(Source::kind).doesNotContain("ASSESSMENT");
        var aSource=captured.sources().stream().filter(s -> s.ref().equals("site:"+a)).findFirst().orElseThrow();
        var facts=json.readTree(aSource.content());
        assertThat(facts.get("industryCode").asString()).isEqualTo(industry);
        assertThat(facts.get("industryName").asString()).isEqualTo("Registered industry");
        assertThat(facts.get("regionCode").asString()).isEqualTo(region);
        assertThat(facts.get("latitude").asDouble()).isEqualTo(37);
        assertThat(facts.get("longitude").asDouble()).isEqualTo(127);
        assertThat(facts.get("areaHa").asDouble()).isEqualTo(12.5);
        assertThat(facts.get("hasBoundary").asBoolean()).isTrue();
        assertThat(aSource.verification()).isEqualTo("USER_RECORDED");
        assertThat(aSource.direct()).isFalse();

        doAnswer(inv -> {
            Request req=inv.getArgument(0);
            return new Result(req.items().stream().map(i -> new Finding(i.indicator().id(),i.siteId(),
                    Assessment.SUPPORT_FOUND,"등록 사실 확인",List.of(),List.of("site:"+i.siteId()),null)).toList(),null);
        }).when(analyzer).review(any());
        long id=start(false).get("id").asLong();
        var request=ArgumentCaptor.forClass(Request.class);
        verify(analyzer).review(request.capture());
        assertThat(request.getValue().items()).hasSize(4).allSatisfy(i -> {
            var registrations=i.sources().stream().filter(s -> s.kind().equals("SITE_REGISTRATION")).toList();
            assertThat(registrations).extracting(Source::siteId).containsExactly(i.siteId());
            var content=json.readTree(registrations.get(0).content());
            if(i.siteId()==a) {
                assertThat(content.get("process").asString()).isEqualTo("PROCESS_A");
                assertThat(content.get("scale").asString()).isEqualTo("SCALE_A");
                assertThat(content.get("materials").asString()).isEqualTo("MATERIAL_A");
            } else {
                assertThat(i.siteId()).isEqualTo(b);
                assertThat(content.get("process").asString()).isEqualTo("PROCESS_B");
                assertThat(content.get("areaHa").isNull() && content.get("scale").isNull() && content.get("materials").isNull()).isTrue();
                assertThat(content.get("hasBoundary").asBoolean()).isFalse();
            }
        });
        var saved=reviews.find(id).orElseThrow();
        assertThat(saved.findings().stream().filter(f -> f.indicatorId()==item))
                .allSatisfy(f -> { assertThat(f.assessment()).isEqualTo(Assessment.SUPPORT_FOUND);
                    assertThat(f.sourceRefs()).containsExactly("site:"+f.siteId()); });
        assertThat(saved.findings().stream().filter(f -> f.indicatorId()==mapItem))
                .allSatisfy(f -> assertThat(f.assessment()).isEqualTo(Assessment.UNCLEAR));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence WHERE org_id=?",Long.class,org)).isZero();

        jdbc.update("UPDATE site SET process_text='NEW_PROCESS_A' WHERE id=?",a);
        var detail=mvc.perform(get("/api/v1/evidence-reviews/"+id).with(authentication(staff)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sourceChanged").value(true))
                .andReturn().getResponse().getContentAsString();
        assertThat(detail).contains("site:"+a,"PROCESS_A","PROCESS_B").doesNotContain("NEW_PROCESS_A","DELETED_PROCESS","FOREIGN_PROCESS");
        assertThat(reviews.find(id).orElseThrow().snapshot().sources()).contains(aSource);
    }
    @Test void 진단_모니터링_과거보고서를_구조화하고_과거와_현재를_구분한다() {
        long project=project();
        long site=jdbc.queryForObject("INSERT INTO site(org_id,name,geom) VALUES(?,'A',ST_SetSRID(ST_Point(127,37),4326)) RETURNING id",Long.class,org);
        jdbc.update("""
                INSERT INTO assessment(site_id,table_versions,radius_m,summary,input,spatial,site_input_revision,result_snapshot)
                VALUES(?,'{}',ARRAY[1000],'{}','{}','{}',0,'{"note":"synthetic current"}')
                """,site);
        jdbc.update("INSERT INTO report_snapshot(org_id,framework_code,format,status,data,file_path) VALUES(?,?,'PDF','DONE','{\"past\":true}','private-server-path')",org,framework);
        long kpi=jdbc.queryForObject("""
                INSERT INTO monitoring_kpi(project_id,name,unit,baseline,baseline_month,target,indicator_codes)
                VALUES(?,'Water','m³',12,'2025-01',10,ARRAY['A']) RETURNING id
                """,Long.class,project);
        jdbc.update("INSERT INTO monitoring_value(kpi_id,month,value,source,updated_at) VALUES(?,'2026-01',11,'DIRECT',now())",kpi);
        var input=sources.capture(org,criteria,"v");
        var byKind=input.snapshot().sources().stream().collect(java.util.stream.Collectors.toMap(Source::kind,s -> s));
        assertThat(byKind.get("ASSESSMENT").current()).isTrue();
        assertThat(byKind.get("PAST_REPORT").current()).isFalse();
        assertThat(byKind.get("PAST_REPORT").content()).doesNotContain("private-server-path");
        assertThat(json.readTree(byKind.get("MONITORING").content()).get("values").size()).isEqualTo(1);
        jdbc.update("UPDATE site SET area_ha=3 WHERE id=?",site);
        assertThat(sources.capture(org,criteria,"v").snapshot().sources().stream().filter(s -> s.kind().equals("ASSESSMENT")).findFirst().orElseThrow().current()).isFalse();
    }
    @Test void 재기동과_같은_입력에서도_DB_실행_식별자를_재사용한다() throws Exception {
        var first=start(false);
        var reader=new kr.terre.domain.evidence.infrastructure.repository.JdbcCompanyReviewRepository(jdbc,json);
        var saved=reader.find(first.get("id").asLong()).orElseThrow();
        var input=sources.capture(org,criteria,saved.snapshot().analyzerVersion());
        var again=reader.claim(org,member,input,false);
        assertThat(again.acquired()).isFalse();
        assertThat(again.review().id()).isEqualTo(saved.id());
        assertThat(again.review().findings()).isEqualTo(saved.findings());
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"company-review-v4","company-review-v5","company-review-v6"})
    void 이전_회사검토_버전은_보존하고_새_정책_검토와_구분한다(String previousPolicy) throws Exception {
        String previousVersion=screener.version()+":"+previousPolicy;
        var previous=reviews.claim(org,member,sources.capture(org,criteria,previousVersion),false);
        reviews.finish(previous.review().id(),previous.token(),Status.SUCCEEDED,null);
        String snapshot=jdbc.queryForObject("SELECT snapshot::text FROM company_evidence_review WHERE id=?",String.class,previous.review().id());
        mvc.perform(get("/api/v1/evidence-reviews/"+previous.review().id()).with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sourceChanged").value(true))
                .andExpect(jsonPath("$.analyzerVersion").value(previousVersion));
        var current=start(false);
        assertThat(current.get("id").asLong()).isNotEqualTo(previous.review().id());
        assertThat(current.get("analyzerVersion").asString()).endsWith(":company-review-v7");
        assertThat(jdbc.queryForObject("SELECT snapshot::text FROM company_evidence_review WHERE id=?",String.class,previous.review().id()))
                .isEqualTo(snapshot);
    }
    @Test void 등록한_사후조사_환경근거는_출처를_보존하고_배출량_검토에서는_제외한다() throws Exception {
        long site=jdbc.queryForObject("INSERT INTO site(org_id,name,geom) VALUES(?,'A',ST_SetSRID(ST_Point(127,37),4326)) RETURNING id",Long.class,org);
        jdbc.update("UPDATE indicator SET site_scoped=true WHERE id=?",item);
        long emission=item("GRI 101-6-c",true);
        item("TNFD C2.1",true);item("TNFD C2.4",true);
        item("TNFD-C2.1-1",true);item("TNFD-C2.4-1",true);item("GRI-101-6-c-1",true);
        long surveyUpload=registerSurvey(site);
        mvc.perform(put("/api/v1/report/items/"+item+"/evidence?site="+site).with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"valueText\":\"BOD 2 mg/L\",\"uploadId\":"+surveyUpload+"}"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/report/items/"+emission+"/evidence?site="+site).with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"valueText\":\"Annual mass 2 t\",\"uploadId\":"+upload+"}"))
                .andExpect(status().isOk());
        long surveyEvidence=jdbc.queryForObject("SELECT id FROM evidence WHERE org_id=? AND upload_id=?",Long.class,org,surveyUpload);
        long massEvidence=jdbc.queryForObject("SELECT id FROM evidence WHERE org_id=? AND upload_id=?",Long.class,org,upload);
        long normalReport=jdbc.queryForObject("INSERT INTO report_snapshot(org_id,framework_code,format,status,data) VALUES(?,?,'PDF','DONE',?::jsonb) RETURNING id",
                Long.class,org,framework,"{\"items\":[{\"evidence\":{\"uploadId\":"+upload+",\"valueText\":\"Annual mass 2 t\"}}]}");
        var surveyReports=new java.util.ArrayList<Long>();
        for(String key:List.of("uploadId","upload_id")) {
            surveyReports.add(jdbc.queryForObject("INSERT INTO report_snapshot(org_id,framework_code,format,status,data) VALUES(?,?,'PDF','DONE',?::jsonb) RETURNING id",
                    Long.class,org,framework,"{\"items\":[{\"evidence\":{\""+key+"\":\""+surveyUpload+"\",\"valueText\":\"BOD 2 mg/L\"}},"
                            +"{\"evidence\":{\"uploadId\":"+upload+",\"valueText\":\"Annual mass 2 t\"}}]}"));
        }
        var captured=sources.capture(org,criteria,"synthetic:company-review-v6");
        var survey=captured.snapshot().sources().stream().filter(s -> s.ref().equals("evidence:"+surveyEvidence)).findFirst().orElseThrow();
        assertThat(survey.kind()).isEqualTo("SURVEY_EVIDENCE");
        assertThat(survey.content()).contains("BOD 2 mg/L");
        assertThat(captured.snapshot().sources().stream().filter(s -> s.ref().equals("report:"+normalReport)))
                .singleElement().satisfies(s -> assertThat(s.kind()).isEqualTo("PAST_REPORT"));
        for(long report:surveyReports) {
            assertThat(captured.snapshot().sources().stream().filter(s -> s.ref().equals("report:"+report)))
                    .singleElement().satisfies(s -> {
                        assertThat(s.kind()).isEqualTo("SURVEY_REPORT");
                        assertThat(s.content()).contains("BOD 2 mg/L","Annual mass 2 t");
                        assertThat(s.current()).isFalse();
                    });
        }
        var items=CompanyReviewRules.items(captured.snapshot(),List.of());
        var stateSources=items.stream().filter(i -> i.indicator().id()==item).findFirst().orElseThrow().sources();
        assertThat(stateSources).extracting(Source::ref).contains("evidence:"+surveyEvidence,"report:"+normalReport);
        for(long report:surveyReports) assertThat(stateSources).extracting(Source::ref).contains("report:"+report);
        assertThat(items.stream().filter(i -> i.indicator().id()!=item)).allSatisfy(i ->
                assertThat(i.sources()).extracting(Source::ref).doesNotContain("evidence:"+surveyEvidence)
                        .doesNotContain(surveyReports.stream().map(id -> "report:"+id).toArray(String[]::new))
                        .contains("evidence:"+massEvidence,"report:"+normalReport));
        assertThat(jdbc.queryForObject("SELECT value_text FROM evidence WHERE id=?",String.class,surveyEvidence)).isEqualTo("BOD 2 mg/L");
    }
    @Test void 삭제사업장의_비공개_첨부가_과거보고서에만_남아도_회사검토로_노출하지_않는다() throws Exception {
        long site=jdbc.queryForObject("INSERT INTO site(org_id,name,geom) VALUES(?,'A',ST_SetSRID(ST_Point(127,37),4326)) RETURNING id",Long.class,org);
        long surveyUpload=registerSurvey(site);
        jdbc.update("INSERT INTO report_snapshot(org_id,framework_code,format,status,data) VALUES(?,?,'PDF','DONE',?::jsonb)",
                org,framework,"{\"items\":[{\"siteId\":"+site+",\"evidence\":{\"uploadId\":"+surveyUpload+",\"valueText\":\"PRIVATE_SURVEY_VALUE\"}}]}");
        jdbc.update("UPDATE site SET deleted_at=now() WHERE id=?",site);
        var captured=sources.capture(org,criteria,"synthetic");
        assertThat(captured.snapshot().sources()).extracting(Source::kind)
                .doesNotContain("SITE_MATERIAL","SURVEY_SUMMARY","SURVEY_EVIDENCE");
        assertThat(captured.snapshot().sources().stream().filter(s -> s.kind().equals("SURVEY_REPORT")))
                .singleElement().satisfies(s -> assertThat(s.content()).contains("PRIVATE_SURVEY_VALUE"));
        var result=json.readTree(mvc.perform(post(url()).with(authentication(token(MemberRole.ADMIN,null)))
                .contentType(MediaType.APPLICATION_JSON).content(body(false)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long review=result.get("id").asLong();
        mvc.perform(get("/api/v1/evidence-reviews/"+review).with(authentication(staff))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/evidence-reviews/"+review).with(authentication(token(MemberRole.ADMIN,null))))
                .andExpect(status().isOk());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "ADMIN,IBAT,PDF", "ADMIN,WWF_BRF,PDF", "CONSULTANT,IBAT,PDF", "CONSULTANT,WWF_BRF,PDF",
            "ADMIN,IBAT,BATCH", "ADMIN,WWF_BRF,BATCH", "CONSULTANT,IBAT,BATCH", "CONSULTANT,WWF_BRF,BATCH",
            "ADMIN,IBAT,CHUNK", "ADMIN,WWF_BRF,CHUNK", "CONSULTANT,IBAT,CHUNK", "CONSULTANT,WWF_BRF,CHUNK"
    })
    void 진행중_분류가_바뀌면_다음_모델호출을_중단하고_과거_검토와_PDF후보를_보존한다(
            MemberRole role,String type,String boundary) throws Exception {
        long oldId=start(false).get("id").asLong();
        String old=jdbc.queryForObject("SELECT to_jsonb(r)::text FROM company_evidence_review r WHERE id=?",String.class,oldId);
        var oldCandidates=jdbc.queryForList("SELECT to_jsonb(c)::text FROM pdf_evidence_candidate c JOIN pdf_analysis a ON a.id=c.analysis_id WHERE a.upload_id=?",String.class,upload);
        Files.writeString(file,"%PDF-1.7 changed synthetic text");
        long site=jdbc.queryForObject("INSERT INTO site(org_id,name,geom) VALUES(?,'A',ST_SetSRID(ST_Point(127,37),4326)) RETURNING id",Long.class,org);
        if(boundary.equals("BATCH")) for(int n=0;n<20;n++) item("BATCH-"+n,false);
        if(boundary.equals("CHUNK")) jdbc.update("""
                INSERT INTO report_snapshot(org_id,framework_code,format,status,data)
                VALUES(?,?,'PDF','DONE',jsonb_build_object('text',repeat('x',250000)))
                """,org,framework);
        Runnable classify=() -> jdbc.update("""
                INSERT INTO site_material(org_id,site_id,upload_id,type,reference_date,page_count,created_by,updated_by)
                VALUES(?,?,?,?,CURRENT_DATE,1,?,?)
                """,org,site,upload,type,member,member);
        clearInvocations(screener,analyzer,executor);
        doAnswer(inv -> {
            List<PdfAnalysis.Definition> definitions=inv.getArgument(2);
            if(boundary.equals("PDF")) classify.run();
            return new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,screener.version(),1,definitions.stream().map(d ->
                    new PdfAnalysis.Candidate(d.id(),1,"registered text","registered text",PdfAnalysis.StatementKind.DOCUMENTED,
                            "2026","company",List.of())).toList(),List.of(),null);
        }).when(screener).analyze(any(),anyString(),anyList());
        doAnswer(inv -> {
            Request request=inv.getArgument(0);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM site_material WHERE upload_id=?",Long.class,upload)).isZero();
            classify.run();
            return new Result(request.items().stream().map(i -> CompanyReviewRules.fallback(i,"원문 확인",TaskKind.VERIFY_EVIDENCE)).toList(),null);
        }).when(analyzer).review(any());
        doNothing().when(executor).execute(any());
        long id=json.readTree(mvc.perform(post(url()).with(authentication(token(role,null)))
                .contentType(MediaType.APPLICATION_JSON).content(body(false))).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        String snapshot=jdbc.queryForObject("SELECT snapshot::text FROM company_evidence_review WHERE id=?",String.class,id);
        var task=ArgumentCaptor.forClass(Runnable.class);
        verify(executor).execute(task.capture());
        task.getValue().run();

        var stopped=reviews.find(id).orElseThrow();
        assertThat(stopped.status()).isEqualTo(Status.FAILED);
        assertThat(stopped.errorCode()).isEqualTo("SOURCE_CHANGED");
        assertThat(jdbc.queryForObject("SELECT type FROM site_material WHERE upload_id=?",String.class,upload)).isEqualTo(type);
        verify(screener).analyze(any(),anyString(),anyList());
        verify(analyzer,times(boundary.equals("PDF")?0:1)).review(any());
        assertThat(jdbc.queryForObject("SELECT snapshot::text FROM company_evidence_review WHERE id=?",String.class,id)).isEqualTo(snapshot);
        assertThat(jdbc.queryForObject("SELECT to_jsonb(r)::text FROM company_evidence_review r WHERE id=?",String.class,oldId)).isEqualTo(old);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pdf_analysis WHERE upload_id=? AND status='SUCCEEDED'",Long.class,upload))
                .isEqualTo(2L);
        assertThat(jdbc.queryForList("SELECT to_jsonb(c)::text FROM pdf_evidence_candidate c JOIN pdf_analysis a ON a.id=c.analysis_id WHERE a.upload_id=?",String.class,upload))
                .hasSize(boundary.equals("BATCH")?22:2).containsAll(oldCandidates)
                .allSatisfy(value -> assertThat(value).contains("registered text"));
        mvc.perform(get("/api/v1/evidence-reviews/"+id).with(authentication(token(MemberRole.ADMIN,null))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sourceChanged").value(true));
        mvc.perform(get("/api/v1/evidence-reviews/"+id).with(authentication(staff))).andExpect(status().isNotFound());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value=MemberRole.class,names={"ADMIN","CONSULTANT"})
    void 분류가_바뀌지_않은_기존_PDF는_두_역할_모두_정상_종합한다(MemberRole role) throws Exception {
        var result=json.readTree(mvc.perform(post(url()).with(authentication(token(role,null)))
                .contentType(MediaType.APPLICATION_JSON).content(body(false))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(result.get("status").asString()).isEqualTo("SUCCEEDED");
        var request=ArgumentCaptor.forClass(Request.class);
        verify(analyzer).review(request.capture());
        assertThat(request.getValue().items()).allSatisfy(i ->
                assertThat(i.sources()).anySatisfy(s -> {
                    assertThat(s.kind()).isEqualTo("PDF_CANDIDATE");
                    assertThat(s.content()).contains("registered text");
                }));
    }
    private long registerSurvey(long site) throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        var pdf=new com.lowagie.text.Document();
        com.lowagie.text.pdf.PdfWriter.getInstance(pdf,bytes);
        pdf.open();pdf.add(new com.lowagie.text.Paragraph("Synthetic survey BOD 2 mg/L"));pdf.close();
        var response=mvc.perform(multipart("/api/v1/sites/"+site+"/materials").with(authentication(owner))
                .file(new MockMultipartFile("file","survey.pdf","application/pdf",bytes.toByteArray()))
                .file(new MockMultipartFile("metadata","","application/json",
                        "{\"type\":\"POST_SURVEY\",\"reportYear\":2026,\"reportScope\":\"project area\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8))))
                .andExpect(status().isCreated()).andReturn().getResponse();
        return json.readTree(response.getContentAsString()).get("uploadId").asLong();
    }
    private long project() {
        region="135-"+UUID.randomUUID().toString().substring(0,12);
        jdbc.update("INSERT INTO admin_region(code,name,full_name,level,geom,source) VALUES(?,'test','test','EMD',ST_GeomFromText('MULTIPOLYGON EMPTY',4326),'test')",region);
        return jdbc.queryForObject("INSERT INTO customer_project(org_id,region_code,start_month) VALUES(?,?,'2026-01') RETURNING id",Long.class,org,region);
    }
    private JsonNode start(boolean retry) throws Exception {
        var response=mvc.perform(post(url()).with(authentication(staff)).contentType(MediaType.APPLICATION_JSON).content(body(retry))).andReturn().getResponse();
        assertThat(response.getStatus()).isIn(200,202);
        return json.readTree(response.getContentAsString());
    }
    private String url() { return "/api/v1/organizations/"+org+"/evidence-reviews"; }
    private String body(boolean retry) { return "{\"periodStart\":\"2026-01-01\",\"periodEnd\":\"2026-12-31\",\"retry\":"+retry+"}"; }
    private long org() { return jdbc.queryForObject("INSERT INTO organization(name,plan,contract_status) VALUES('synthetic','FREE','ACTIVE') RETURNING id",Long.class); }
    private long item(String code,boolean scoped) { return jdbc.queryForObject("INSERT INTO indicator(framework_code,code,name,evidence_rule,input_type,sort,active,site_scoped) VALUES(?,?,'synthetic','corp','file',999,true,?) RETURNING id",Long.class,framework,code,scoped); }
    private ActorAuthenticationToken token(MemberRole role,Long organization) {
        var jwt=Jwt.withTokenValue("company135-"+role).header("alg","none").subject(Long.toString(member)).build();
        return new ActorAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_"+role)),new Actor(member,role,organization));
    }
}
