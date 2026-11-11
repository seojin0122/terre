package kr.terre.domain.report.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.IOException;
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
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.domain.report.model.ReportSnapshotSource;
import kr.terre.domain.report.model.ReportFormat;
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
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * #59/#84, 실제 스냅샷 수집기, DB 작업 저장, XLSX/PDF 생성과 HTTP 다운로드를 한 흐름으로 검사한다.
 * 인증 토큰 저장소와 작업 실행 시점만 대역이며 ReportSnapshotSource와 업무 서비스는 대체하지 않는다.
 * 지정한 시험 DB의 UUID 스키마와 이 클래스의 임시 폴더만 사용한다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ReportSnapshotCaptureIntegrationTest {
    private static final String SCHEMA = "report_capture71_" + UUID.randomUUID().toString().replace("-", "");
    private static final String OTHER_FRAMEWORK = "CAP71";
    private static final Path ROOT = temporaryDirectory();
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ReportSnapshotSource source;
    @MockitoBean TokenStore tokens;
    @MockitoBean(name = "reportExportExecutor") Executor executor;
    private final Deque<Runnable> tasks = new ArrayDeque<>();
    private final Map<String, Long> tnfd = new LinkedHashMap<>();
    private final Map<String, Long> other = new LinkedHashMap<>();

    @DynamicPropertySource
    static void isolated(DynamicPropertyRegistry properties) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://(?:localhost|127[.]0[.]0[.]1|db|postgres|postgis)(?::[0-9]+)?/terre_tiles_test(?:\\?.*)?")) {
            throw new IllegalStateException("로컬 또는 CI 전용 terre_tiles_test DB를 명시해야 합니다.");
        }
        properties.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        properties.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", ""));
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        properties.add("terre.upload-dir", () -> ROOT.resolve("uploads").toString());
        properties.add("terre.company-dir", () -> ROOT.resolve("empty-company").toString());
        properties.add("terre.company-mapping-file", () -> "");
        properties.add("terre.admin-password", () -> "");
    }

    @BeforeEach
    void fixture() throws Exception {
        assertThat(db.queryForObject("select current_database()", String.class)).isEqualTo("terre_tiles_test");
        assertThat(db.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        assertThat(mockingDetails(source).isMock()).isFalse();
        db.execute("truncate organization cascade");
        db.update("delete from indicator where code like 'CAP71-%'");
        // 새로 만든 스키마의 기본 지표를 비활성화하여 모집단을 합성 항목 네 개로 한정한다.
        db.update("update indicator set active=false");
        db.update("insert into organization(id,name,plan,contract_status) values (1000,'합성 수집 기업','PRO','ACTIVE'),(2000,'다른 기업','PRO','ACTIVE')");
        db.update("insert into member(id,org_id,email,password_hash,name,role,status) values (10001,1000,'capture71@example.test','unused','합성 담당자','CORP','ACTIVE')");
        db.update("insert into framework(code,name,version) values ('TNFD','합성 TNFD','당시 판'),(?,'다른 공시 기준','다른 판') on conflict(code) do update set name=excluded.name,version=excluded.version", OTHER_FRAMEWORK);
        db.update("insert into industry(code,name,scheme) values ('CAP710','합성 업종','KSIC11') on conflict(code) do nothing");
        db.update("insert into site(id,org_id,name,geom,industry_code,area_ha) values "
                + "(4101,1000,'첫 사업장',ST_SetSRID(ST_MakePoint(127,35),4326),'CAP710',1),"
                + "(4102,1000,'두 번째 사업장',ST_SetSRID(ST_MakePoint(128,36),4326),'CAP710',2),"
                + "(4201,2000,'타 기업 비공개 사업장',ST_SetSRID(ST_MakePoint(129,37),4326),'CAP710',3)");
        db.update("insert into app_setting(key,value) values ('plan.paywall_enabled','false') on conflict(key) do update set value=excluded.value");
        db.update("""
                insert into data_source(code,name,provider,license,as_of,used_for,sort)
                values ('CAP71_BOUNDARY','합성 행정경계','합성 기관','합성 이용조건','당시 기준','지역 확인',1),
                       ('CAP71_SPECIES','합성 공식 종 목록','합성 종 기관','합성 이용조건',null,'종명과 등급',2)
                on conflict(code) do update set name=excluded.name,as_of=excluded.as_of
                """);
        tnfd.clear(); other.clear();
        indicators("TNFD", tnfd, "TNFD");
        indicators(OTHER_FRAMEWORK, other, "OTHER");
        long current = assessment(4101, false);
        long stale = assessment(4102, true);
        for (Map<String, Long> ids : List.of(tnfd, other)) {
            evidence(ids.get("text"), "{\"valueText\":\"처음 정책 문장\",\"uploadId\":null}");
            evidence(ids.get("number"), "{\"valueNum\":0,\"unit\":\"m3\",\"uploadId\":null}");
            mvc.perform(put("/api/v1/report/items/{id}/explanation", ids.get("reason")).with(authentication(auth()))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"NOT_MEASURABLE\",\"reason\":\"아직 측정하지 않음\",\"plan\":\"다음 분기 측정\"}"))
                    .andExpect(status().isOk());
            automatic(ids.get("diag"), 4101, current, "현재 진단 근거");
            automatic(ids.get("diag"), 4102, stale, "만료된 진단 문장 제외");
        }
        tasks.clear();
        doAnswer(invocation -> { tasks.addLast(invocation.getArgument(0)); return null; }).when(executor).execute(any());
    }

    @Test
    void actualItemsSummaryAndCaptureUseSameCompanyWidePopulationAndKeepZeroAndExplanation() throws Exception {
        JsonNode summary = read("/api/v1/report/summary?framework=TNFD");
        JsonNode items = read("/api/v1/report/items?framework=TNFD");
        assertThat(summary.path("totalItems").asLong()).isEqualTo(4);
        assertThat(summary.path("met").asLong()).isEqualTo(2);
        assertThat(summary.path("explained").asLong()).isEqualTo(1);
        assertThat(summary.path("unmet").asLong()).isEqualTo(1);
        long met = 0;
        for (JsonNode item : items) if (item.path("status").asString().equals("met")) met++;
        assertThat(met).isEqualTo(summary.path("met").asLong());

        long id = create("TNFD", 4101L);
        JsonNode data = snapshot(id);
        assertThat(data.at("/coverage/total").asLong()).isEqualTo(summary.path("totalItems").asLong());
        assertThat(data.at("/coverage/fulfilled").asLong()).isEqualTo(summary.path("met").asLong());
        assertThat(data.at("/coverage/explained").asLong()).isEqualTo(summary.path("explained").asLong());
        assertThat(data.at("/coverage/pct").asDouble()).isCloseTo(summary.path("responseRate").asDouble() * 100, within(0.0001));
        assertThat(data.path("sites").size()).isEqualTo(2);
        assertThat(data.path("sites").toString()).contains("첫 사업장", "두 번째 사업장").doesNotContain("타 기업 비공개 사업장");
        assertThat(data.path("referenceSourcesAtExport").toString()).contains("합성 행정경계", "합성 공식 종 목록", "당시 기준");
        assertThat(data.path("sources").toString()).contains("생성 시점 참고자료", "합성 기관", "합성 이용조건");
        JsonNode diag = indicator(data, "CAP71-diag");
        assertThat(diag.path("fulfilled").asBoolean()).isFalse();
        assertThat(data.toString()).contains("현재 진단 근거", "아직 측정하지 않음", "다음 분기 측정")
                .doesNotContain("만료된 진단 문장 제외");
        JsonNode number = indicator(data, "CAP71-number");
        assertThat(number.path("fulfilled").asBoolean()).isTrue();
        assertThat(number.path("evidence").get(0).path("valueNum").decimalValue()).isEqualByComparingTo("0");
        drain();
        String text = workbookText(download(id));
        assertThat(text).contains("첫 사업장", "두 번째 사업장", "처음 정책 문장", "아직 측정하지 않음", "현재 진단 근거")
                .doesNotContain("만료된 진단 문장 제외", "타 기업 비공개 사업장");
    }

    @Test
    void otherFrameworkStillUsesTnfdLeapAndKeepsNineteenAssessmentCandidates() throws Exception {
        long id = create(OTHER_FRAMEWORK, null);
        long pdfId = create(ReportFormat.PDF, OTHER_FRAMEWORK, null);
        JsonNode data = snapshot(id);
        JsonNode pdfData = snapshot(pdfId);
        assertSameCapturedContent(data, pdfData);
        assertThat(data.at("/framework/code").asString()).isEqualTo(OTHER_FRAMEWORK);
        assertThat(data.at("/leap/stages").size()).isEqualTo(4);
        assertThat(data.at("/leap/stages").toString()).contains("TNFD-L", "TNFD-E", "TNFD-A", "TNFD-P")
                .doesNotContain("OTHER-L", "OTHER-E", "OTHER-A", "OTHER-P");
        assertThat(data.path("sites").toString()).contains("과거 후보 01", "과거 후보 19", "진단 당시 후보19");
        drain();
        String text = workbookText(download(id));
        assertThat(text).contains("다른 공시 기준", "TNFD LEAP", "과거 후보 01", "과거 후보 19", "진단 당시 후보19");
        String pdf = pdfText(download(pdfId));
        assertThat(pdf).contains("다른 공시 기준", "TNFD LEAP", "TNFD-L", "TNFD-E", "TNFD-A", "TNFD-P",
                "진단 당시 후보19", "이해상충 고지");
        for (int candidate = 1; candidate <= 19; candidate++) {
            assertThat(pdf).contains(String.format("과거 후보 %02d", candidate));
        }
    }

    @Test
    void actualPdfAndExcelUseTheSameEvidencePopulationLeapAndFrozenNotice() throws Exception {
        long xlsxId = create("TNFD", 4101L);
        long pdfId = create(ReportFormat.PDF, "TNFD", 4101L);
        JsonNode xlsxData = snapshot(xlsxId);
        JsonNode pdfData = snapshot(pdfId);
        assertSameCapturedContent(xlsxData, pdfData);
        assertThat(pdfData.at("/coverage/total").asLong()).isEqualTo(4);
        assertThat(pdfData.at("/coverage/fulfilled").asLong()).isEqualTo(2);
        assertThat(pdfData.at("/coverage/explained").asLong()).isEqualTo(1);
        assertThat(pdfData.at("/coverage/pct").asDouble()).isEqualTo(50);
        assertThat(pdfData.at("/conflictNotice/title").asString()).isEqualTo("이해상충 고지");
        assertThat(pdfData.at("/conflictNotice/body").isArray()).isTrue();
        assertThat(pdfData.at("/conflictNotice/body").size()).isGreaterThan(0);
        assertThat(indicator(pdfData, "CAP71-number").path("evidence").get(0).path("valueNum").decimalValue())
                .isEqualByComparingTo("0");
        drain();
        String pdf = pdfText(download(pdfId));
        String xlsx = workbookText(download(xlsxId));
        for (String value : List.of("첫 사업장", "두 번째 사업장", "처음 정책 문장", "아직 측정하지 않음", "다음 분기 측정",
                "현재 진단 근거", "합성 행정경계")) {
            assertThat(pdf.replaceAll("\\s+", "")).contains(value.replaceAll("\\s+", ""));
            assertThat(xlsx).contains(value);
        }
        assertThat(pdf).containsPattern("(?<![0-9.])0(?:[.]0+)?\\s*m3(?![A-Za-z0-9])").contains("이해상충 고지")
                .doesNotContain("만료된 진단 문장 제외", "타 기업 비공개 사업장");
        for (JsonNode paragraph : pdfData.at("/conflictNotice/body")) {
            assertThat(pdf.replaceAll("\\s+", "")).contains(paragraph.asString().replaceAll("\\s+", ""));
        }
    }

    @Test
    void changesAfterCaptureCannotChangeFrozenDataOrDelayedWorkerOutputOrPastDownloadBytes() throws Exception {
        long id = create("TNFD", null);
        long pdfId = create(ReportFormat.PDF, "TNFD", null);
        String frozen = snapshot(id).toString();
        String frozenPdf = snapshot(pdfId).toString();
        List<String> notice = new ArrayList<>();
        for (JsonNode paragraph : snapshot(pdfId).at("/conflictNotice/body")) notice.add(paragraph.asString());
        // 생성 요청은 커밋됐지만 큐를 아직 실행하지 않았다. 현재 DB를 바꾼 뒤에도 저장한 값만 파일로 만들어야 한다.
        evidence(tnfd.get("text"), "{\"valueText\":\"나중 정책 문장\",\"uploadId\":null}");
        db.update("update site set name='나중 사업장 이름',process_text='나중 공정' where id=4101");
        db.update("update framework set name='나중 공시 이름',version='나중 판' where code='TNFD'");
        db.update("update data_source set name='나중 출처 이름',as_of='나중 기준' where code='CAP71_BOUNDARY'");
        drain();
        byte[] before = download(id);
        assertThat(workbookText(before)).contains("처음 정책 문장", "첫 사업장", "합성 TNFD", "합성 행정경계", "당시 기준")
                .doesNotContain("나중 정책 문장", "나중 사업장 이름", "나중 공시 이름", "나중 출처 이름", "나중 기준");
        assertThat(snapshot(id).toString()).isEqualTo(frozen);
        byte[] pdfBefore = download(pdfId);
        String pdf = pdfText(pdfBefore);
        assertThat(pdf).contains("처음 정책 문장", "첫 사업장", "합성 TNFD", "합성 행정경계", "당시 기준", "이해상충 고지")
                .doesNotContain("나중 정책 문장", "나중 사업장 이름", "나중 공시 이름", "나중 출처 이름", "나중 기준");
        for (String paragraph : notice) {
            assertThat(pdf.replaceAll("\\s+", "")).contains(paragraph.replaceAll("\\s+", ""));
        }
        assertThat(snapshot(pdfId).toString()).isEqualTo(frozenPdf);
        db.update("update organization set name='다시 바뀐 기업' where id=1000");
        assertThat(download(id)).containsExactly(before);
        assertThat(download(pdfId)).containsExactly(pdfBefore);
    }

    @Test
    void savedProtectedCountSurvivesSnapshotAndDelayedPdfExcelExportWithoutDetailedRows() throws Exception {
        db.update("""
                update assessment set spatial='{"coreRadiusM":5000,"locationLevel":"MID",
                 "protectedLayerAvailable":true,"protectedWithinCore":6}'::jsonb
                where site_id=4101
                """);
        long excelId = create(ReportFormat.XLSX, "TNFD", null);
        long pdfId = create(ReportFormat.PDF, "TNFD", null);
        JsonNode frozen = snapshot(excelId);
        JsonNode first = frozen.path("sites").get(0);
        assertThat(first.path("protectedWithinCore").asInt()).isEqualTo(6);
        assertThat(first.path("protectedAreas").isNull()).isTrue();
        assertThat(frozen.path("sites").get(1).has("protectedWithinCore")).isFalse(); // 과거 입력의 진단은 제외

        // 큐 실행 전에 현재 진단이 바뀌어도 요청 시점의 집계6을 파일에 쓴다.
        db.update("update assessment set spatial=jsonb_set(spatial,'{protectedWithinCore}','99') where site_id=4101");
        drain();
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(download(excelId)))) {
            boolean found = false;
            for (var row : workbook.getSheet("사업장 진단")) {
                String label = new DataFormatter().formatCellValue(row.getCell(0));
                if (label.startsWith("반경 ") && label.endsWith(" 보호지역")) {
                    assertThat(row.getCell(1).getNumericCellValue()).isEqualTo(6);
                    found = true;
                }
            }
            assertThat(found).isTrue();
        }
        try (var pdf = new PdfReader(download(pdfId))) {
            var text = new StringBuilder();
            var extractor = new PdfTextExtractor(pdf);
            for (int page = 1; page <= pdf.getNumberOfPages(); page++) text.append(extractor.getTextFromPage(page));
            assertThat(text.toString().replaceAll("\\s+", "")).containsPattern("반경[0-9.]+km보호지역6곳")
                    .contains("진단에보호지역상세목록이저장되지않았습니다.");
        }
        assertThat(snapshot(excelId).toString()).isEqualTo(frozen.toString());
    }

    private void indicators(String framework, Map<String, Long> ids, String disclosurePrefix) {
        ids.put("text", indicator(framework, "text", "corp", "text", "CORP_INPUT", "L", disclosurePrefix + "-L", 1));
        ids.put("number", indicator(framework, "number", "corp", "number", "CORP_INPUT", "P", disclosurePrefix + "-P", 2));
        ids.put("reason", indicator(framework, "reason", "corp", "text", "CORP_INPUT", "A", disclosurePrefix + "-A", 3));
        ids.put("diag", indicator(framework, "diag", "diag", "auto", "SECURED", "E", disclosurePrefix + "-E", 4));
    }
    private long indicator(String framework, String suffix, String rule, String input, String evidenceClass, String leap, String disclosure, int sort) {
        return db.queryForObject("""
                insert into indicator(framework_code,code,name,evidence_rule,input_type,evidence_class,sort,active,site_scoped,leap_stage,disclosure_code)
                values (?,? ,?, ?,?,?,?,true,false,?,?) returning id
                """, Long.class, framework, "CAP71-" + suffix, "합성 " + suffix,
                rule, input, evidenceClass, sort, leap, disclosure);
    }
    private long assessment(long site, boolean stale) {
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (int i = 1; i <= 19; i++) candidates.add(Map.of("code", String.format("%04d", i), "title", String.format("과거 후보 %02d", i)));
        Map<String, Object> mapping = Map.of("edition", "ISIC Rev.5", "status", "REQUIRES_ACTIVITY_DETAIL",
                "requiresActivityDetail", true, "candidates", candidates, "provenance", Map.of("versionId", 719,
                        "label", "진단 당시 후보19", "sources", Map.of("basis", "합성 연결 근거")));
        Map<String, Object> input = Map.of("industryCode", "CAP710", "industryName", "합성 업종", "industryMapping", mapping);
        Map<String, Object> summary = Map.of("industry", Map.of("code", "CAP710", "name", "합성 업종", "industryMapping", mapping),
                "locationLevel", "MID", "groupCounts", Map.of("FIRST", 1, "CHECK", 0, "REFERENCE", 0));
        Map<String, Object> result = Map.of("pressures", List.of(), "issues", List.of(), "recommendations", List.of(), "tableVersions", List.of());
        return db.queryForObject("""
                insert into assessment(site_id,created_by,table_versions,radius_m,summary,input,spatial,site_input_revision,result_snapshot)
                select id,10001,'{}'::jsonb,'{1000,3000,5000}',?::jsonb,?::jsonb,'{}'::jsonb,
                       input_revision + ?,?::jsonb from site where id=? returning id
                """, Long.class, json.writeValueAsString(summary), json.writeValueAsString(input), stale ? 999 : 0,
                json.writeValueAsString(result), site);
    }
    private void automatic(long indicator, long site, long assessment, String text) {
        db.update("""
                insert into evidence(org_id,site_id,indicator_id,value_text,source_kind,source_label,confidence,verification,class,updated_at,assessment_id,origin_key)
                values (1000,?, ?,?,'DIAG','합성 진단','MEDIUM','PREDICTED','SECURED',now(),?,'assessment')
                """, site, indicator, text, assessment);
    }
    private void evidence(long indicator, String body) throws Exception {
        mvc.perform(put("/api/v1/report/items/{id}/evidence", indicator).with(authentication(auth()))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }
    private long create(String framework, Long siteId) throws Exception {
        return create(ReportFormat.XLSX, framework, siteId);
    }
    private long create(ReportFormat format, String framework, Long siteId) throws Exception {
        String body = json.writeValueAsString(Map.of("format", format.name(), "framework", framework));
        if (siteId != null) body = body.substring(0, body.length() - 1) + ",\"siteId\":" + siteId + "}";
        var response = mvc.perform(post("/api/v1/report/exports").with(authentication(auth()))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted()).andReturn().getResponse();
        return json.readTree(response.getContentAsString()).path("id").asLong();
    }
    private JsonNode read(String url) throws Exception {
        return json.readTree(mvc.perform(get(url).with(authentication(auth()))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private JsonNode snapshot(long id) { return json.readTree(db.queryForObject("select data::text from report_snapshot where id=?", String.class, id)); }
    private byte[] download(long id) throws Exception {
        return mvc.perform(get("/api/v1/report/exports/{id}/file", id).with(authentication(auth())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    }
    private JsonNode indicator(JsonNode data, String code) {
        for (JsonNode row : data.path("indicators")) if (row.path("code").asString().equals(code)) return row;
        throw new AssertionError("합성 근거항목이 스냅샷에 없습니다: " + code);
    }
    private void drain() { while (!tasks.isEmpty()) tasks.removeFirst().run(); }
    private static ActorAuthenticationToken auth() {
        Actor actor = new Actor(10001, MemberRole.CORP, 1000L);
        return new ActorAuthenticationToken(Jwt.withTokenValue("capture71-synthetic").header("alg", "none").subject("10001").build(),
                List.of(new SimpleGrantedAuthority("ROLE_CORP")), actor);
    }
    private static String workbookText(byte[] content) throws IOException {
        StringBuilder text = new StringBuilder();
        DataFormatter format = new DataFormatter();
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            workbook.forEach(sheet -> sheet.forEach(row -> row.forEach(cell -> text.append(format.formatCellValue(cell)).append('\n'))));
        }
        return text.toString();
    }
    /** 생성 시각과 작업 번호는 달라도, 두 형식이 고정한 업무 내용은 같아야 한다. */
    private static void assertSameCapturedContent(JsonNode xlsx, JsonNode pdf) {
        for (String key : List.of("org", "framework", "coverage", "indicators", "sites", "tableVersions", "leap",
                "sources", "referenceSourcesAtExport", "conflictNotice")) {
            assertThat(pdf.path(key)).as("동일 생성 입력의 %s", key).isEqualTo(xlsx.path(key));
        }
    }
    private static String pdfText(byte[] content) throws IOException {
        PdfReader reader = new PdfReader(content);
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
    private static Path temporaryDirectory() {
        try { return Files.createTempDirectory("terre-capture71-").toAbsolutePath().normalize(); }
        catch (IOException e) { throw new ExceptionInInitializerError(e); }
    }
    @AfterAll
    void cleanOwnSchemaAndFiles() throws IOException {
        assertThat(SCHEMA).matches("report_capture71_[a-f0-9]{32}");
        db.execute("drop schema " + SCHEMA + " cascade");
        Path temporary = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
        assertThat(ROOT).isNotEqualTo(temporary);
        assertThat(ROOT.startsWith(temporary)).isTrue();
        assertThat(ROOT.getFileName().toString()).startsWith("terre-capture71-");
        try (var paths = Files.walk(ROOT)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                assertThat(path.toAbsolutePath().normalize().startsWith(ROOT)).isTrue();
                Files.deleteIfExists(path);
            }
        }
    }
}
