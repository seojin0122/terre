package kr.terre.domain.evidence.presentation;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.lowagie.text.Document;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import kr.terre.domain.evidence.model.CompanyEvidenceAnalyzer;
import kr.terre.domain.evidence.model.CompanyEvidenceReview;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.*;
import kr.terre.domain.evidence.model.CompanyEvidenceSources;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.evidence.model.PdfScreener;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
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
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 합성 PDF와 격리 DB로 자료 등록·요약 수정·기존 분석 경계의 보존을 확인한다. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class SiteMaterialIntegrationTest {
    @TempDir static Path dir;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("terre.upload-dir", () -> dir.toString());
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CompanyEvidenceSources sources;
    @MockitoBean PdfScreener screener;
    @MockitoBean CompanyEvidenceAnalyzer analyzer;
    @MockitoBean(name="companyReviewExecutor") Executor executor;
    private long org, otherOrg, member, otherMember, site, otherSite, item;
    private String framework;
    private ActorAuthenticationToken owner, outsider, admin, consultant;
    private byte[] original;
    private static final String VERSION = "gms-responses:gpt-6-luna:pdf-evidence-v10";
    private static final byte[] PREVIEW = {(byte)0xff, (byte)0xd8, 1};
    private final Criteria criteria = new Criteria(LocalDate.of(2025,1,1), LocalDate.of(2025,12,31));

    @BeforeEach void setup() throws Exception {
        org=organization(); otherOrg=organization();
        member=member(org); otherMember=member(otherOrg);
        owner=token(MemberRole.CORP,org,member); outsider=token(MemberRole.CORP,otherOrg,otherMember);
        admin=token(MemberRole.ADMIN,null,member); consultant=token(MemberRole.CONSULTANT,null,member);
        site=site(org); otherSite=site(otherOrg);
        framework="M"+UUID.randomUUID().toString().substring(0,8);
        jdbc.update("INSERT INTO framework(code,name,sort) VALUES(?,'synthetic',999)",framework);
        jdbc.update("INSERT INTO org_framework VALUES(?,?)",org,framework);
        item=jdbc.queryForObject("""
                INSERT INTO indicator(framework_code,code,name,evidence_rule,input_type,sort,active,site_scoped)
                VALUES(?,'A','synthetic summary','corp','file',999,true,true) RETURNING id
                """,Long.class,framework);
        original=pdf(2);
        when(screener.version()).thenReturn(VERSION);
        when(screener.analyze(any(),anyString(),anyList())).thenAnswer(inv -> success());
        when(screener.renderPage(any(),anyString(),anyInt(),nullable(String.class)))
                .thenReturn(java.util.Optional.of(PREVIEW));
        when(analyzer.review(any())).thenAnswer(inv -> {
            Request request=inv.getArgument(0);
            return new Result(request.items().stream().map(i -> new Finding(i.indicator().id(),i.siteId(),
                    Assessment.UNCLEAR,"원문 확인",List.of("기간과 범위를 확인해 주세요."),List.of(),
                    new SuggestedTask(TaskKind.VERIFY_EVIDENCE,"자료 확인","원문을 확인해 주세요.",Priority.MEDIUM))).toList(),null);
        });
        doAnswer(inv -> { ((Runnable)inv.getArgument(0)).run(); return null; }).when(executor).execute(any());
    }

    @AfterEach void cleanup() throws Exception {
        for(long o:new long[]{org,otherOrg}) {
            jdbc.update("DELETE FROM company_evidence_review WHERE org_id=?",o);
            jdbc.update("DELETE FROM pdf_analysis WHERE org_id=?",o);
            jdbc.update("DELETE FROM evidence WHERE org_id=?",o);
            jdbc.update("DELETE FROM indicator_explanation WHERE org_id=?",o);
            jdbc.update("DELETE FROM survey_summary WHERE material_id IN (SELECT id FROM site_material WHERE org_id=?)",o);
            jdbc.update("DELETE FROM site_material WHERE org_id=?",o);
            jdbc.update("DELETE FROM upload WHERE org_id=?",o);
            jdbc.update("DELETE FROM site WHERE org_id=?",o);
            jdbc.update("DELETE FROM org_framework WHERE org_id=?",o);
            jdbc.update("DELETE FROM member WHERE org_id=?",o);
            jdbc.update("DELETE FROM organization WHERE id=?",o);
        }
        jdbc.update("DELETE FROM indicator WHERE framework_code=?",framework);
        jdbc.update("DELETE FROM framework WHERE code=?",framework);
    }

    @Test void 요약의_원문표현과_기준값_현재값_기간_쪽을_보존한다() throws Exception {
        JsonNode registered=register("POST_SURVEY");
        long id=registered.get("id").asLong();
        assertThat(registered.get("siteId").asLong()).isEqualTo(site);
        assertThat(registered.get("orgId").asLong()).isEqualTo(org);
        assertThat(registered.get("pageCount").asInt()).isEqualTo(2);
        assertThat(registered.get("surveyYearLabel").asString()).isEqualTo("2차년도(원문)");
        var rows=List.of(row("BOD","1.20 ~ 4.50",1),row("수목","0",2),row("소음",null,2));
        JsonNode saved=replace(id,0,rows);
        assertThat(saved.get("revision").asLong()).isEqualTo(1);
        assertThat(saved.at("/rows/0/baselineValue").asString()).isEqualTo("불검출");
        assertThat(saved.at("/rows/0/currentValue").asString()).isEqualTo("1.20 ~ 4.50");
        assertThat(saved.at("/rows/0/baselineYear").asInt()).isEqualTo(2020);
        assertThat(saved.at("/rows/0/period").asString()).isEqualTo("2025년 상반기");
        assertThat(saved.at("/rows/0/unit").asString()).isEqualTo("mg/L");
        assertThat(saved.at("/rows/0/compliance").asString()).isEqualTo("기준 만족(원문)");
        assertThat(saved.at("/rows/0/measures").asString()).isEqualTo("저감시설 운영");
        assertThat(saved.at("/rows/0/method").asString()).isEqualTo("수질공정시험");
        assertThat(saved.at("/rows/0/sourcePage").asInt()).isEqualTo(1);
        assertThat(saved.at("/rows/1/currentValue").asString()).isEqualTo("0");
        assertThat(saved.at("/rows/2/currentValue").isNull()).isTrue();
        mvc.perform(get("/api/v1/materials/"+id).with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.reportScope").value("사업지구 전체"))
                .andExpect(jsonPath("$.rows[2].currentValue").value(nullValue()));
        mvc.perform(get("/api/v1/sites/"+site+"/materials").with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        assertThat(count("evidence")).isZero();
        assertThat(count("pdf_analysis")).isZero();
    }

    @Test void 기존_업로드와_같이_파일명_공백을_정리하고_대문자_PDF를_등록한다() throws Exception {
        var result=mvc.perform(multipart("/api/v1/sites/"+site+"/materials")
                .file(new MockMultipartFile("file","synthetic.PDF ","application/pdf",original))
                .file(new MockMultipartFile("metadata","metadata.json","application/json",json.writeValueAsBytes(metadata("POST_SURVEY"))))
                .with(authentication(owner))).andExpect(status().isCreated()).andReturn();
        long upload=json.readTree(result.getResponse().getContentAsString()).get("uploadId").asLong();
        assertThat(jdbc.queryForObject("SELECT file_name FROM upload WHERE id=?",String.class,upload)).isEqualTo("synthetic.PDF");
        mvc.perform(get("/api/v1/uploads/"+upload+"/file").with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(content().bytes(original));
    }

    @ParameterizedTest @ValueSource(strings={"2025.75","2025.000000000000000000001","1e100"})
    void 소수_보고연도와_정수범위_초과는_신규파일과_DB등록_없이_거절한다(String value) throws Exception {
        long before=filesCount();
        var invalid=metadata("POST_SURVEY");invalid.put("reportYear",new BigDecimal(value));
        mvc.perform(multipart("/api/v1/sites/"+site+"/materials")
                .file(new MockMultipartFile("file","synthetic.pdf","application/pdf",original))
                .file(new MockMultipartFile("metadata","metadata.json","application/json",json.writeValueAsBytes(invalid)))
                .with(authentication(owner))).andExpect(status().isBadRequest());
        assertThat(count("site_material")).isZero();
        assertThat(count("upload")).isZero();
        assertThat(filesCount()).isEqualTo(before);
    }

    @ParameterizedTest @CsvSource({"revision,1.75","revision,-0.75","revision,9223372036854775808",
            "baselineYear,2020.75","sourcePage,1.75","sourcePage,1.000000000000000000001","sourcePage,2147483648"})
    void 수정번호_기준연도_쪽수의_소수와_범위초과는_기존요약을_바꾸지_않는다(String field,String value) throws Exception {
        long id=register("POST_SURVEY").get("id").asLong();
        replace(id,0,List.of(row("기존 항목","0.00",1)));
        var changed=row("변경 항목","9.99",1);
        Map<String,Object> body=new LinkedHashMap<>();body.put("revision",1);body.put("rows",List.of(changed));
        if(field.equals("revision")) body.put("revision",new BigDecimal(value));else changed.put(field,new BigDecimal(value));
        mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/materials/"+id).with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.rows.length()").value(1)).andExpect(jsonPath("$.rows[0].item").value("기존 항목"))
                .andExpect(jsonPath("$.rows[0].currentValue").value("0.00"))
                .andExpect(jsonPath("$.rows[0].sourcePage").value(1)).andExpect(jsonPath("$.rows[0].baselineYear").value(2020));
    }

    @Test void 정수와_같은_소수표기는_정확하게_변환하고_실측값의_원문은_보존한다() throws Exception {
        var values=metadata("POST_SURVEY");values.put("reportYear",new BigDecimal("2025.0"));
        var registered=mvc.perform(multipart("/api/v1/sites/"+site+"/materials")
                .file(new MockMultipartFile("file","synthetic.pdf","application/pdf",original))
                .file(new MockMultipartFile("metadata","metadata.json","application/json",json.writeValueAsBytes(values)))
                .with(authentication(owner))).andExpect(status().isCreated()).andExpect(jsonPath("$.reportYear").value(2025)).andReturn();
        long id=json.readTree(registered.getResponse().getContentAsString()).get("id").asLong();
        var row=row("BOD","0.00",1);row.put("sourcePage",new BigDecimal("1.0"));row.put("baselineYear",new BigDecimal("2020.0"));
        mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("revision",new BigDecimal("0.0"),"rows",List.of(row)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.rows[0].sourcePage").value(1)).andExpect(jsonPath("$.rows[0].baselineYear").value(2020))
                .andExpect(jsonPath("$.rows[0].currentValue").value("0.00"));
    }

    @ParameterizedTest @ValueSource(ints={-1,0,3,501})
    void 실제_원본에_없는_쪽은_여러행을_전부_저장하지_않는다(int page) throws Exception {
        long id=register("POST_SURVEY").get("id").asLong();
        replace(id,0,List.of(row("원래 항목","0",1)));
        mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("revision",1,"rows",List.of(row("정상 행","1~2",1),row("잘못된 행","3~4",page))))))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/materials/"+id).with(authentication(owner)))
                .andExpect(jsonPath("$.revision").value(1)).andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].item").value("원래 항목"));
    }

    @Test void 과거_revision으로_덮어쓰지_않는다() throws Exception {
        long id=register("POST_SURVEY").get("id").asLong();
        replace(id,0,List.of(row("BOD","1~2",1)));
        mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(summary(0,List.of(row("BOD","9~10",1)))))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/materials/"+id).with(authentication(owner)))
                .andExpect(jsonPath("$.rows[0].currentValue").value("1~2"));
    }

    @Test void 요약표_천행을_보존하고_상한초과_수정은_기존자료를_바꾸지_않는다() throws Exception {
        long id=register("POST_SURVEY").get("id").asLong();
        List<Map<String,Object>> rows=new ArrayList<>();
        for(int index=0;index<1000;index++) rows.add(row("항목 "+index,Integer.toString(index),1));
        JsonNode saved=replace(id,0,rows);
        assertThat(saved.get("rows").size()).isEqualTo(1000);
        assertThat(saved.at("/rows/999/currentValue").asString()).isEqualTo("999");
        rows.add(row("상한 초과","1000",2));
        mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(summary(1,rows)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/materials/"+id).with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.rows.length()").value(1000))
                .andExpect(jsonPath("$.rows[0].currentValue").value("0"))
                .andExpect(jsonPath("$.rows[999].currentValue").value("999"));
    }

    @Test void NUL은_원문에서_삭제하지_않고_등록과_요약수정을_사백으로_거절한다() throws Exception {
        long before=filesCount();
        for(String field:List.of("surveyYearLabel","reportScope")) {
            var invalid=metadata("POST_SURVEY");
            invalid.put(field,"원문\0문자");
            mvc.perform(multipart("/api/v1/sites/"+site+"/materials")
                    .file(new MockMultipartFile("file","synthetic.pdf","application/pdf",original))
                    .file(new MockMultipartFile("metadata","metadata.json","application/json",json.writeValueAsBytes(invalid)))
                    .with(authentication(owner))).andExpect(status().isBadRequest());
        }
        assertThat(count("upload")).isZero();
        assertThat(count("site_material")).isZero();
        assertThat(filesCount()).isEqualTo(before);
        long id=register("POST_SURVEY").get("id").asLong();
        replace(id,0,List.of(row("원래 항목","0",1)));
        mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(summary(1,List.of(row("BOD","1\0~2",1)))))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/materials/"+id).with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].item").value("원래 항목"))
                .andExpect(jsonPath("$.rows[0].currentValue").value("0"));
    }

    @Test void 두번째_행의_DB_오류는_앞선_행과_revision도_롤백한다() throws Exception {
        long id=register("POST_SURVEY").get("id").asLong();
        replace(id,0,List.of(row("원래 항목","0",1)));
        String constraint="summary_reject_"+UUID.randomUUID().toString().replace("-","");
        jdbc.execute("ALTER TABLE survey_summary ADD CONSTRAINT "+constraint
                +" CHECK (NOT (material_id="+id+" AND item='synthetic rejection')) NOT VALID");
        try {
            mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(summary(1,List.of(row("첫 행","1~2",1),row("synthetic rejection","3~4",2)))))
                    .andExpect(status().isServiceUnavailable());
            mvc.perform(get("/api/v1/materials/"+id).with(authentication(owner)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
                    .andExpect(jsonPath("$.rows.length()").value(1)).andExpect(jsonPath("$.rows[0].item").value("원래 항목"));
        } finally { jdbc.execute("ALTER TABLE survey_summary DROP CONSTRAINT "+constraint); }
    }

    @Test void 같은_revision의_동시_수정은_한번만_성공한다() throws Exception {
        long id=register("POST_SURVEY").get("id").asLong();
        var pool=Executors.newFixedThreadPool(2);
        try {
            List<Callable<Integer>> calls=new ArrayList<>();
            for(String value:List.of("1~2","3~4")) calls.add(() -> mvc.perform(
                    put("/api/v1/materials/"+id+"/summary").with(authentication(owner))
                    .contentType(MediaType.APPLICATION_JSON).content(summary(0,List.of(row("BOD",value,1)))))
                    .andReturn().getResponse().getStatus());
            var results=pool.invokeAll(calls);
            assertThat(List.of(results.get(0).get(),results.get(1).get())).containsExactlyInAnyOrder(200,409);
        } finally { pool.shutdownNow(); }
        assertThat(jdbc.queryForObject("SELECT revision FROM site_material WHERE id=?",Long.class,id)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT current_value FROM survey_summary WHERE material_id=?",String.class,id)).isIn("1~2","3~4");
    }

    @Test void 소수_수정번호의_동시요청은_정상요청의_revision을_차지하지_않는다() throws Exception {
        long id=register("POST_SURVEY").get("id").asLong();
        replace(id,0,List.of(row("원래 항목","0.00",1)));
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        var pool=Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> valid=()-> {
                barrier.await(5,java.util.concurrent.TimeUnit.SECONDS);
                return mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(summary(1,List.of(row("정상 항목","2.00",1)))))
                        .andReturn().getResponse().getStatus();
            };
            Callable<Integer> invalid=()-> {
                barrier.await(5,java.util.concurrent.TimeUnit.SECONDS);
                return mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("revision",new BigDecimal("1.75"),
                                "rows",List.of(row("잘못된 항목","9.99",1)))))).andReturn().getResponse().getStatus();
            };
            var results=pool.invokeAll(List.of(valid,invalid));
            assertThat(List.of(results.get(0).get(),results.get(1).get())).containsExactly(200,400);
        } finally { pool.shutdownNow(); }
        mvc.perform(get("/api/v1/materials/"+id).with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.rows[0].item").value("정상 항목"))
                .andExpect(jsonPath("$.rows[0].currentValue").value("2.00"));
    }

    @Test void 타기업_사업장과_삭제_사업장은_등록하지_않는다() throws Exception {
        long before=filesCount();
        registerRequest(owner,otherSite,"POST_SURVEY",original).andExpect(status().isNotFound());
        jdbc.update("UPDATE site SET deleted_at=now() WHERE id=?",site);
        registerRequest(owner,site,"POST_SURVEY",original).andExpect(status().isNotFound());
        assertThat(count("upload")).isZero();
        assertThat(count("site_material")).isZero();
        assertThat(filesCount()).isEqualTo(before);
    }

    @Test void 자료와_원본과_미리보기의_권한_경계가_동일하다() throws Exception {
        JsonNode saved=register("POST_SURVEY");
        long id=saved.get("id").asLong(), upload=saved.get("uploadId").asLong();
        for(var actor:List.of(owner,admin)) {
            mvc.perform(get("/api/v1/materials/"+id).with(authentication(actor))).andExpect(status().isOk());
            mvc.perform(get("/api/v1/uploads/"+upload+"/file").with(authentication(actor)))
                    .andExpect(status().isOk()).andExpect(content().bytes(original));
            mvc.perform(get("/api/v1/uploads/"+upload+"/pages/1").with(authentication(actor)))
                    .andExpect(status().isOk()).andExpect(content().bytes(PREVIEW));
        }
        for(var actor:List.of(outsider,consultant)) {
            mvc.perform(get("/api/v1/materials/"+id).with(authentication(actor))).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/uploads/"+upload+"/file").with(authentication(actor))).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/uploads/"+upload+"/pages/1").with(authentication(actor))).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/sites/"+site+"/materials").with(authentication(actor))).andExpect(status().isNotFound());
            mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(actor))
                    .contentType(MediaType.APPLICATION_JSON).content(summary(0,List.of(row("BOD","1~2",1)))))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/v1/materials/"+id)).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest @ValueSource(strings={"IBAT","WWF_BRF"})
    void 열람용_PDF는_직접_분석과_회사종합에서_분석기를_호출하지_않는다(String type) throws Exception {
        JsonNode registered=register(type);
        long id=registered.get("id").asLong(), upload=registered.get("uploadId").asLong();
        mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("indicatorIds",List.of(item)))))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(summary(0,List.of(row("BOD","1~2",1)))))
                .andExpect(status().isBadRequest());
        assertThat(sources.capture(org,criteria,"synthetic").snapshot().documents()).isEmpty();
        JsonNode reviewed=review(admin);
        assertThat(reviewed.get("status").asString()).isEqualTo("SUCCEEDED");
        verify(screener,never()).analyze(any(),anyString(),anyList());
        verify(screener,never()).analyze(any(),anyString(),anyList(),any());
        mvc.perform(get("/api/v1/uploads/"+upload+"/file").with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(content().bytes(original));
    }

    @ParameterizedTest @ValueSource(strings={"IBAT","WWF_BRF"})
    void 엑셀_원본도_등록조회다운로드하고_PDF분석으로_전달하지_않는다(String type) throws Exception {
        byte[] spreadsheet;
        try(var workbook=new XSSFWorkbook();var output=new ByteArrayOutputStream()) {
            workbook.createSheet("synthetic").createRow(0).createCell(0).setCellValue("원문 합성 자료");
            workbook.write(output); spreadsheet=output.toByteArray();
        }
        JsonNode registered=json.readTree(mvc.perform(multipart("/api/v1/sites/"+site+"/materials")
                .file(new MockMultipartFile("file","synthetic.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",spreadsheet))
                .file(new MockMultipartFile("metadata","metadata.json","application/json",json.writeValueAsBytes(metadata(type))))
                .with(authentication(owner))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        long id=registered.get("id").asLong(),upload=registered.get("uploadId").asLong();
        assertThat(registered.get("pageCount").isNull()).isTrue();
        assertThat(registered.get("rows").isEmpty()).isTrue();
        mvc.perform(get("/api/v1/materials/"+id).with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.referenceDate").value("2025-06-30"));
        mvc.perform(get("/api/v1/uploads/"+upload+"/file").with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(content().bytes(spreadsheet));
        for(var actor:List.of(consultant,outsider)) {
            mvc.perform(get("/api/v1/materials/"+id).with(authentication(actor))).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/uploads/"+upload+"/file").with(authentication(actor))).andExpect(status().isNotFound());
        }
        mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("indicatorIds",List.of(item)))))
                .andExpect(status().isBadRequest());
        assertThat(sources.capture(org,criteria,"synthetic").snapshot().documents()).isEmpty();
        assertThat(review(admin).get("status").asString()).isEqualTo("SUCCEEDED");
        verify(screener,never()).analyze(any(),anyString(),anyList());
        verify(screener,never()).analyze(any(),anyString(),anyList(),any());
    }

    @Test void 사후조사는_명시한_분석만_실행하고_후보를_요약표와_분리한다() throws Exception {
        JsonNode registered=register("POST_SURVEY");
        long id=registered.get("id").asLong(),upload=registered.get("uploadId").asLong();
        JsonNode analyzed=analyze(owner,upload);
        assertThat(analyzed.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(analyzed.at("/candidates/0/quote").asString()).isEqualTo("BOD 1~2 mg/L");
        assertThat(count("pdf_analysis")).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM survey_summary WHERE material_id=?",Long.class,id)).isZero();
        assertThat(count("evidence")).isZero();
        replace(id,0,List.of(row("BOD","1~2",1)));
        review(admin);
        verify(screener,times(1)).analyze(any(),anyString(),anyList());
        mvc.perform(get("/api/v1/screenings/"+analyzed.get("id").asLong()).with(authentication(consultant)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/screenings/"+analyzed.get("id").asLong()).with(authentication(owner)))
                .andExpect(status().isOk());
    }

    @Test void 요약표_변경은_검토_지문만_바꾸고_과거_검토와_원본은_보존한다() throws Exception {
        JsonNode material=register("POST_SURVEY");
        long id=material.get("id").asLong();
        replace(id,0,List.of(row("BOD","1.20 ~ 4.50",1)));
        var old=sources.capture(org,criteria,"synthetic");
        var source=old.snapshot().sources().stream().filter(s -> s.ref().equals("survey:"+id+":0")).findFirst().orElseThrow();
        assertThat(source.kind()).isEqualTo("SURVEY_SUMMARY");
        assertThat(source.siteId()).isEqualTo(site);
        assertThat(source.verification()).isEqualTo("USER_RECORDED");
        assertThat(source.direct()).isFalse();
        assertThat(source.content()).contains("1.20 ~ 4.50","불검출","2025년 상반기");
        long reviewId=review(admin).get("id").asLong();
        String snapshot=jdbc.queryForObject("SELECT snapshot::text FROM company_evidence_review WHERE id=?",String.class,reviewId);
        replace(id,1,List.of(row("BOD","9 ~ 10",1)));
        assertThat(sources.capture(org,criteria,"synthetic").fingerprint()).isNotEqualTo(old.fingerprint());
        mvc.perform(get("/api/v1/evidence-reviews/"+reviewId).with(authentication(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sourceChanged").value(true));
        assertThat(jdbc.queryForObject("SELECT snapshot::text FROM company_evidence_review WHERE id=?",String.class,reviewId))
                .isEqualTo(snapshot);
        assertThat(count("evidence")).isZero();
        assertThat(count("assessment")).isZero();
        mvc.perform(get("/api/v1/uploads/"+material.get("uploadId").asLong()+"/file").with(authentication(owner)))
                .andExpect(content().bytes(original));
    }

    @Test void 기존_후보와_승인은_새_등록과_요약수정_후에도_동일하다() throws Exception {
        long upload=legacyUpload();
        JsonNode result=analyze(owner,upload);
        long analysisId=result.get("id").asLong();
        String approvalUrl="/api/v1/screenings/"+analysisId+"/candidates/0/range-evidence";
        String approval=mvc.perform(post(approvalUrl).with(authentication(admin)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("siteId",site,"rangeOrdinals",List.of(0)))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String before=jdbc.queryForObject("SELECT pdf_range_details::text FROM evidence WHERE org_id=?",String.class,org);
        long id=register("POST_SURVEY").get("id").asLong();
        replace(id,0,List.of(row("BOD","9~10",1)));
        mvc.perform(get(approvalUrl+"?siteId="+site).with(authentication(consultant)))
                .andExpect(status().isOk()).andExpect(content().json(approval));
        mvc.perform(get("/api/v1/screenings/"+analysisId).with(authentication(consultant)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.candidates[0].quote").value("BOD 1~2 mg/L"));
        assertThat(jdbc.queryForObject("SELECT pdf_range_details::text FROM evidence WHERE org_id=?",String.class,org)).isEqualTo(before);
        assertThat(count("pdf_analysis")).isEqualTo(1L);
        assertThat(count("evidence")).isEqualTo(1L);
    }

    @Test void 새_자료의_수동_근거는_선택한_사업장에만_연결한다() throws Exception {
        long upload=register("POST_SURVEY").get("uploadId").asLong();
        long secondSite=site(org);
        mvc.perform(put("/api/v1/report/items/"+item+"/evidence?site="+secondSite).with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(manual(upload)))
                .andExpect(status().isNotFound());
        long common=indicator("COMMON",false);
        mvc.perform(put("/api/v1/report/items/"+common+"/evidence").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(manual(upload)))
                .andExpect(status().isNotFound());
        assertThat(count("evidence")).isZero();
        mvc.perform(put("/api/v1/report/items/"+item+"/evidence?site="+site).with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(manual(upload)))
                .andExpect(status().isOk());
    }

    @Test void 새_자료의_범위_승인도_선택한_사업장과_일치해야_한다() throws Exception {
        long upload=register("POST_SURVEY").get("uploadId").asLong();
        long analysis=analyze(owner,upload).get("id").asLong();
        long secondSite=site(org);
        String url="/api/v1/screenings/"+analysis+"/candidates/0/range-evidence";
        mvc.perform(post(url).with(authentication(admin)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("siteId",secondSite,"rangeOrdinals",List.of(0)))))
                .andExpect(status().isNotFound());
        mvc.perform(post(url).with(authentication(admin)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rangeOrdinals\":[0]}"))
                .andExpect(status().isBadRequest());
        assertThat(count("evidence")).isZero();
        mvc.perform(post(url).with(authentication(admin)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("siteId",site,"rangeOrdinals",List.of(0)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.siteId").value(site));
    }

    @ParameterizedTest @ValueSource(strings={"GRI 101-6-c","TNFD C2.1","TNFD C2.4",
            "GRI-101-6-c-1","TNFD-C2.1-1","TNFD-C2.4-1"})
    void 사후조사_농도_원본은_배출량_근거에_수동첨부하지_않는다(String code) throws Exception {
        long upload=register("POST_SURVEY").get("uploadId").asLong();
        long emissions=indicator(code,true);
        mvc.perform(put("/api/v1/report/items/"+emissions+"/evidence?site="+site).with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(manual(upload)))
                .andExpect(status().isBadRequest());
        assertThat(count("evidence")).isZero();
    }

    @ParameterizedTest @ValueSource(strings={"GRI 101-7-a","GRI 101-7-b","GRI-101-7-a-1","GRI-101-7-b-1"})
    void 환경상태_지표는_배출량_금지_안내가_있어도_원본첨부와_요약검토를_허용한다(String code) throws Exception {
        var material=register("POST_SURVEY");
        long upload=material.get("uploadId").asLong();
        long target=indicator(code,true);
        jdbc.update("UPDATE indicator SET name='환경 상태와 조치',required_data=? WHERE id=?",
                "주변 환경 농도이며 오염물질 배출량 지표로 사용하지 않음",target);
        replace(material.get("id").asLong(),0,List.of(row("BOD","1~2",1)));
        mvc.perform(put("/api/v1/report/items/"+target+"/evidence?site="+site).with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(manual(upload))).andExpect(status().isOk());
        review(admin);
        var requests=ArgumentCaptor.forClass(Request.class);
        verify(analyzer).review(requests.capture());
        var matching=requests.getValue().items().stream().filter(i -> i.indicator().id()==target).findFirst().orElseThrow();
        assertThat(matching.sources()).extracting(Source::kind).contains("SURVEY_SUMMARY","SURVEY_EVIDENCE");
        assertThat(count("evidence")).isEqualTo(1L);
    }

    @ParameterizedTest @CsvSource({"TNFD-C2.1-1,true","TNFD-C2.4-1,true","GRI-101-6-c-1,true",
            "GRI-101-7-a-1,false","GRI-101-7-b-1,false","TNFD-C2.10-1,false"})
    void 수동연결과_범위승인은_같은_세부코드_정책을_따르고_거절시_기존근거를_보존한다(String code,boolean emission) throws Exception {
        jdbc.update("UPDATE indicator SET code=?,name='정의 항목',site_scoped=true,required_data=? WHERE id=?",code,
                code.startsWith("GRI-101-7")?"주변 환경 농도이며 오염물질 배출량 지표로 사용하지 않음":"연간 자료",item);
        long legacy=legacyUpload();
        String manualUrl="/api/v1/report/items/"+item+"/evidence?site="+site;
        mvc.perform(put(manualUrl).with(authentication(owner)).contentType(MediaType.APPLICATION_JSON).content(manual(legacy)))
                .andExpect(status().isOk());
        String previous=jdbc.queryForObject("SELECT to_jsonb(e)::text FROM evidence e WHERE org_id=?",String.class,org);
        long upload=register("POST_SURVEY").get("uploadId").asLong();
        long analysis=analyze(owner,upload).get("id").asLong();
        mvc.perform(put(manualUrl).with(authentication(owner)).contentType(MediaType.APPLICATION_JSON).content(manual(upload)))
                .andExpect(emission?status().isBadRequest():status().isOk());
        mvc.perform(post("/api/v1/screenings/"+analysis+"/candidates/0/range-evidence").with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("siteId",site,"rangeOrdinals",List.of(0)))))
                .andExpect(emission?status().isBadRequest():status().isOk());
        if(emission) {
            assertThat(jdbc.queryForObject("SELECT to_jsonb(e)::text FROM evidence e WHERE org_id=?",String.class,org)).isEqualTo(previous);
        } else {
            String approval=jdbc.queryForObject("SELECT pdf_range_details::text FROM evidence WHERE org_id=? AND pdf_range_details IS NOT NULL",String.class,org);
            assertThat(approval).contains("DOCUMENTED","BOD 1~2 mg/L");
        }
        assertThat(count("pdf_analysis")).isEqualTo(1L);
    }

    @Test void 기존_미분류_원본은_종전처럼_같은_기업의_다른_사업장에_연결할_수_있다() throws Exception {
        long upload=legacyUpload(),secondSite=site(org);
        mvc.perform(put("/api/v1/report/items/"+item+"/evidence?site="+secondSite).with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(manual(upload))).andExpect(status().isOk());
        long analysis=analyze(owner,upload).get("id").asLong();
        mvc.perform(post("/api/v1/screenings/"+analysis+"/candidates/0/range-evidence").with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("siteId",secondSite,"rangeOrdinals",List.of(0)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.siteId").value(secondSite));
    }

    @Test void 보고서_조회는_비공개_근거를_미충족으로_바꾸지_않고_접근을_거절한다() throws Exception {
        long upload=register("POST_SURVEY").get("uploadId").asLong();
        mvc.perform(put("/api/v1/report/items/"+item+"/evidence?site="+site).with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(manual(upload))).andExpect(status().isOk());
        String url="/api/v1/report/items?framework="+framework+"&org="+org+"&site="+site;
        for(var actor:List.of(owner,admin)) {
            mvc.perform(get(url).with(authentication(actor))).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].status").value("met"))
                    .andExpect(jsonPath("$[0].evidence.uploadId").value(upload))
                    .andExpect(jsonPath("$[0].evidence.fileName").value("synthetic.pdf"))
                    .andExpect(jsonPath("$[0].evidence.valueText").value("원문을 확인한 입력"));
        }
        String hidden=mvc.perform(get(url).with(authentication(consultant))).andExpect(status().isForbidden())
                .andReturn().getResponse().getContentAsString();
        assertThat(hidden).doesNotContain("synthetic.pdf","원문을 확인한 입력");
        assertThat(count("evidence")).isEqualTo(1L);
    }

    @Test void 기존_미분류_파일의_보고서_근거는_컨설턴트도_종전처럼_조회한다() throws Exception {
        long upload=legacyUpload();
        mvc.perform(put("/api/v1/report/items/"+item+"/evidence?site="+site).with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(manual(upload))).andExpect(status().isOk());
        String url="/api/v1/report/items?framework="+framework+"&org="+org+"&site="+site;
        for(var actor:List.of(owner,admin,consultant)) {
            mvc.perform(get(url).with(authentication(actor))).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].status").value("met"))
                    .andExpect(jsonPath("$[0].evidence.uploadId").value(upload))
                    .andExpect(jsonPath("$[0].evidence.fileName").value("legacy.pdf"))
                    .andExpect(jsonPath("$[0].evidence.valueText").value("원문을 확인한 입력"));
        }
    }

    @ParameterizedTest @ValueSource(booleans={true,false})
    void 컨설턴트의_설명_저장_응답도_기존_비공개_근거를_노출하지_않는다(boolean privateMaterial) throws Exception {
        long upload=privateMaterial?register("POST_SURVEY").get("uploadId").asLong():legacyUpload();
        mvc.perform(put("/api/v1/report/items/"+item+"/evidence?site="+site).with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(manual(upload))).andExpect(status().isOk());
        var response=mvc.perform(put("/api/v1/report/items/"+item+"/explanation?org="+org+"&site="+site)
                .with(authentication(consultant)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"NOT_MATERIAL\",\"reason\":\"원문 확인이 필요한 합성 사유\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.explanation.kind").value("NOT_MATERIAL"))
                .andReturn().getResponse().getContentAsString();
        if(privateMaterial) {
            assertThat(json.readTree(response).get("evidence").isNull()).isTrue();
            assertThat(response).doesNotContain("synthetic.pdf","원문을 확인한 입력");
        } else {
            assertThat(json.readTree(response).at("/evidence/uploadId").asLong()).isEqualTo(upload);
            assertThat(json.readTree(response).at("/evidence/fileName").asString()).isEqualTo("legacy.pdf");
            assertThat(json.readTree(response).at("/evidence/valueText").asString()).isEqualTo("원문을 확인한 입력");
        }
        assertThat(jdbc.queryForObject("SELECT value_text FROM evidence WHERE org_id=?",String.class,org))
                .isEqualTo("원문을 확인한 입력");
    }

    @Test void 새_자료가_있는_기업의_검토_시작은_컨설턴트에게_노출하지_않는다() throws Exception {
        register("POST_SURVEY");
        mvc.perform(post(reviewUrl()).with(authentication(consultant)).contentType(MediaType.APPLICATION_JSON).content(reviewBody()))
                .andExpect(status().isNotFound());
        verify(analyzer,never()).review(any());
        verify(screener,never()).analyze(any(),anyString(),anyList());
    }

    @Test void 잘못된_PDF는_원본과_DB에_남지_않는다() throws Exception {
        long before=filesCount();
        registerRequest(owner,site,"POST_SURVEY","%PDF-1.7 damaged".getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .andExpect(status().is4xxClientError());
        assertThat(count("upload")).isZero();
        assertThat(count("site_material")).isZero();
        assertThat(filesCount()).isEqualTo(before);
    }

    @Test void 실제페이지보다_큰_선언쪽수는_등록하지_않고_기존요약을_보존한다() throws Exception {
        long id=register("POST_SURVEY").get("id").asLong();
        replace(id,0,List.of(row("기존 항목","0",2)));
        long before=filesCount();
        String content=new String(original,java.nio.charset.StandardCharsets.ISO_8859_1);
        String changed=content.replace("/Count 2","/Count 9");
        assertThat(changed).isNotEqualTo(content);
        registerRequest(owner,site,"POST_SURVEY",changed.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1))
                .andExpect(status().isBadRequest());
        assertThat(filesCount()).isEqualTo(before);
        assertThat(count("upload")).isEqualTo(1L);
        assertThat(count("site_material")).isEqualTo(1L);
        mvc.perform(get("/api/v1/materials/"+id).with(authentication(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.rows[0].currentValue").value("0"))
                .andExpect(jsonPath("$.rows[0].sourcePage").value(2));
        register("POST_SURVEY");
        assertThat(count("site_material")).isEqualTo(2L);
    }

    @Test void 분석쪽수_상한과_별개로_긴_원본과_마지막쪽_요약을_보관한다() throws Exception {
        JsonNode material=json.readTree(registerRequest(owner,site,"POST_SURVEY",pdf(501))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertThat(material.get("pageCount").asInt()).isEqualTo(501);
        JsonNode saved=replace(material.get("id").asLong(),0,List.of(row("마지막 요약","미측정",501)));
        assertThat(saved.at("/rows/0/sourcePage").asInt()).isEqualTo(501);
        assertThat(saved.at("/rows/0/currentValue").asString()).isEqualTo("미측정");
        verify(screener,never()).analyze(any(),anyString(),anyList());
    }

    @Test void ENCORE는_새_자료_유형으로_받지_않는다() throws Exception {
        registerRequest(owner,site,"ENCORE",original).andExpect(status().isBadRequest());
        assertThat(count("site_material")).isZero();
        assertThat(count("upload")).isZero();
    }

    @Test void 커밋_시점_실패에도_DB와_신규_파일이_함께_정리된다() throws Exception {
        String suffix=UUID.randomUUID().toString().replace("-","");
        String function="material_commit_"+suffix,trigger="material_commit_"+suffix;
        long before=filesCount();
        jdbc.execute("CREATE FUNCTION "+function+"() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'synthetic commit failure'; END $$");
        try {
            jdbc.execute("CREATE CONSTRAINT TRIGGER "+trigger+" AFTER INSERT ON site_material DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.org_id="+org+") EXECUTE FUNCTION "+function+"()");
            registerRequest(owner,site,"POST_SURVEY",original).andExpect(status().is5xxServerError());
            assertThat(count("upload")).isZero();
            assertThat(count("site_material")).isZero();
            assertThat(filesCount()).isEqualTo(before);
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS "+trigger+" ON site_material");
            jdbc.execute("DROP FUNCTION "+function+"()");
        }
        register("POST_SURVEY");
        assertThat(count("site_material")).isEqualTo(1L);
    }

    private org.springframework.test.web.servlet.ResultActions registerRequest(ActorAuthenticationToken actor,long selectedSite,
            String type,byte[] bytes) throws Exception {
        return mvc.perform(multipart("/api/v1/sites/"+selectedSite+"/materials")
                .file(new MockMultipartFile("file","synthetic.pdf","application/pdf",bytes))
                .file(new MockMultipartFile("metadata","metadata.json","application/json",json.writeValueAsBytes(metadata(type))))
                .with(authentication(actor)));
    }
    private JsonNode register(String type) throws Exception {
        return json.readTree(registerRequest(owner,site,type,original).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }
    private Map<String,Object> metadata(String type) {
        Map<String,Object> values=new LinkedHashMap<>();
        values.put("type",type);
        if(type.equals("POST_SURVEY")) {
            values.put("reportYear",2025); values.put("surveyYearLabel","2차년도(원문)"); values.put("reportScope","사업지구 전체");
        } else values.put("referenceDate","2025-06-30");
        return values;
    }
    private Map<String,Object> row(String name,String current,int page) {
        Map<String,Object> values=new LinkedHashMap<>();
        values.put("item",name); values.put("period","2025년 상반기"); values.put("baselineYear",2020);
        values.put("baselineValue","불검출"); values.put("currentValue",current); values.put("unit","mg/L");
        values.put("compliance","기준 만족(원문)"); values.put("measures","저감시설 운영"); values.put("method","수질공정시험");
        values.put("sourcePage",page); return values;
    }
    private String summary(long revision,List<Map<String,Object>> rows) { return json.writeValueAsString(Map.of("revision",revision,"rows",rows)); }
    private String manual(long upload) { return json.writeValueAsString(Map.of("uploadId",upload,"valueText","원문을 확인한 입력")); }
    private long indicator(String code,boolean scoped) {
        return jdbc.queryForObject("""
                INSERT INTO indicator(framework_code,code,name,evidence_rule,input_type,sort,active,site_scoped)
                VALUES(?,?,'synthetic','corp','file',999,true,?) RETURNING id
                """,Long.class,framework,code,scoped);
    }
    private JsonNode replace(long id,long revision,List<Map<String,Object>> rows) throws Exception {
        MvcResult response=mvc.perform(put("/api/v1/materials/"+id+"/summary").with(authentication(owner))
                .contentType(MediaType.APPLICATION_JSON).content(summary(revision,rows))).andExpect(status().isOk()).andReturn();
        return json.readTree(response.getResponse().getContentAsString());
    }
    private JsonNode analyze(ActorAuthenticationToken actor,long upload) throws Exception {
        return json.readTree(mvc.perform(post("/api/v1/uploads/"+upload+"/screenings").with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("indicatorIds",List.of(item)))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private long legacyUpload() throws Exception {
        return json.readTree(mvc.perform(multipart("/api/v1/uploads").file(new MockMultipartFile("file","legacy.pdf","application/pdf",original))
                .with(authentication(owner))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }
    private PdfAnalysis.Result success() {
        var range=new PdfAnalysis.VisualRange("BOD",new BigDecimal("1"),new BigDecimal("2"),"mg/L","2025년 상반기",1,
                List.of(0.1,0.2,0.3,0.4),PdfAnalysis.RangeStatus.OCR_MATCHED);
        var candidate=new PdfAnalysis.Candidate(item,1,"BOD 1~2 mg/L","BOD 1~2 mg/L",PdfAnalysis.StatementKind.DOCUMENTED,
                "2025년 상반기","사업지구 전체",List.of(),PdfAnalysis.EvidenceType.OCR,List.of(),List.of(range),List.of(List.of(0.1,0.2,0.3,0.4)));
        return new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,VERSION,2,List.of(candidate),List.of(),null);
    }
    private JsonNode review(ActorAuthenticationToken actor) throws Exception {
        return json.readTree(mvc.perform(post(reviewUrl()).with(authentication(actor)).contentType(MediaType.APPLICATION_JSON).content(reviewBody()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private String reviewUrl() { return "/api/v1/organizations/"+org+"/evidence-reviews"; }
    private String reviewBody() { return "{\"periodStart\":\"2025-01-01\",\"periodEnd\":\"2025-12-31\"}"; }
    private long count(String table) {
        if(table.equals("assessment")) return jdbc.queryForObject("SELECT count(*) FROM assessment WHERE site_id=?",Long.class,site);
        return jdbc.queryForObject("SELECT count(*) FROM "+table+" WHERE org_id=?",Long.class,org);
    }
    private long filesCount() throws Exception {
        try(var paths=Files.walk(dir)) { return paths.filter(Files::isRegularFile).count(); }
    }
    private long organization() { return jdbc.queryForObject("INSERT INTO organization(name,plan,contract_status) VALUES('synthetic148','FREE','ACTIVE') RETURNING id",Long.class); }
    private long member(long organization) { return jdbc.queryForObject("INSERT INTO member(org_id,email,password_hash,name,role,status) VALUES(?,?,'x','synthetic148','CORP','ACTIVE') RETURNING id",Long.class,organization,UUID.randomUUID()+"@example.test"); }
    private long site(long organization) { return jdbc.queryForObject("INSERT INTO site(org_id,name,geom) VALUES(?,'synthetic148',ST_SetSRID(ST_Point(127,37),4326)) RETURNING id",Long.class,organization); }
    private ActorAuthenticationToken token(MemberRole role,Long organization,long id) {
        var jwt=Jwt.withTokenValue("material148-"+role).header("alg","none").subject(Long.toString(id)).build();
        return new ActorAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_"+role)),new Actor(id,role,organization));
    }
    private byte[] pdf(int pages) throws Exception {
        var bytes=new ByteArrayOutputStream();
        Document document=new Document(); PdfWriter.getInstance(document,bytes); document.open();
        for(int page=1;page<=pages;page++) { if(page>1) document.newPage(); document.add(new Paragraph("Synthetic page "+page)); }
        document.close(); return bytes.toByteArray();
    }
}
