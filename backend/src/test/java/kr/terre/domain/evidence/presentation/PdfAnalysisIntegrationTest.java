package kr.terre.domain.evidence.presentation;

import static org.assertj.core.api.Assertions.*;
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
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.evidence.model.PdfAnalysisRepository;
import kr.terre.domain.evidence.model.PdfScreener;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.*;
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
    @MockitoBean PdfScreener screener;
    private long org, member, otherOrg, otherMember, upload, item, otherItem;
    private Path file;
    private ActorAuthenticationToken owner, outsider;
    private final String version = "gms-responses:gpt-6-luna:pdf-evidence-v3";

    @BeforeEach void prepare() throws Exception {
        org = organization(); otherOrg = organization();
        member = member(org); otherMember = member(otherOrg);
        owner = token(member,org);
        outsider = token(otherMember,otherOrg);
        item = item("number"); otherItem = item("text");
        file = dir.resolve(UUID.randomUUID()+".pdf");
        Files.writeString(file,"%PDF-1.7 synthetic");
        upload = jdbc.queryForObject("""
                INSERT INTO upload(org_id,file_name,mime,storage_path,uploaded_by,uploaded_at)
                VALUES(?,'report.pdf','application/pdf',?,?,now()) RETURNING id
                """,Long.class,org,file.toString(),member);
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
        when(screener.renderPage(eq(file),eq("report.pdf"),eq(1),nullable(String.class))).thenAnswer(inv ->
                java.util.Optional.of(Files.readString(file).equals(original)?oldImage:newImage));
        var first=analyze(owner,upload,item);
        String firstUrl=first.at("/candidates/0/visualEvidence/0/previewUrl").asString();
        assertThat(firstUrl).isEqualTo("/api/v1/screenings/"+first.get("id").asLong()+"/pages/1");
        mvc.perform(get(firstUrl).with(authentication(owner))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andExpect(content().bytes(oldImage));
        verify(screener).renderPage(file,"report.pdf",1,first.get("fileSha256").asString());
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

    private PdfAnalysisRepository.Claim claim(String hash) {
        return repository.claim(upload,org,member,hash,"fixture-sha",version,
                List.of(new PdfAnalysis.Definition(item,"TNFD","TEST","synthetic item","requirements","number",false)));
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
