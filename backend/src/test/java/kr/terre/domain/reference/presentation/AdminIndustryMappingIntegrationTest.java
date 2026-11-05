package kr.terre.domain.reference.presentation;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.reference.application.ApplyCompanyWorkbookService;
import kr.terre.domain.reference.application.ValidateCompanyWorkbookService;
import kr.terre.domain.reference.infrastructure.workbook.CompanyIndustryMappingFixtures;
import kr.terre.domain.reference.model.CompanyIndustryMappingReader;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 합성 파일과 전용 스키마로 관리자 적용·이력·활성화의 권한과 원자성을 확인한다. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class AdminIndustryMappingIntegrationTest {
    private static final String BASE = "/api/v1/admin/isic5-mappings";
    private static final String SCHEMA = "mapping_admin107_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final String[] TABLES = {"report_snapshot", "assessment", "site", "org_framework", "member", "organization", "indicator",
            "industry_pressure", "energy_source_pressure", "issue_activity", "table_version", "industry_isic",
            "isic", "industry", "activity_type", "issue_type", "energy_source", "pressure_type", "data_source"};

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired ApplyCompanyWorkbookService company;
    @Autowired ValidateCompanyWorkbookService legacyReader;
    @Autowired CompanyIndustryMappingReader mappingReader;
    private long org;
    private long admin;
    private long site;

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry properties) {
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        properties.add("spring.datasource.hikari.connection-init-sql", () -> "SET search_path TO " + SCHEMA + ", public");
        properties.add("terre.company-dir", () -> "./build/" + SCHEMA + "/no-company-files");
        properties.add("terre.company-mapping-file", () -> "");
    }

    @BeforeEach
    void prepare() throws Exception {
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        jdbc.execute("TRUNCATE TABLE " + String.join(", ", Arrays.stream(TABLES).map(t -> SCHEMA + "." + t).toList()) + " RESTART IDENTITY CASCADE");
        byte[] legacy = CompanyIndustryMappingFixtures.legacy(1);
        assertThat(company.apply(legacyReader.validate(new ByteArrayInputStream(legacy)), sha(legacy)).applied()).isTrue();
        org = jdbc.queryForObject("insert into organization(name,plan,contract_status) values('관리자 회귀 기업','FREE','ACTIVE') returning id", Long.class);
        admin = jdbc.queryForObject("""
                insert into member(email,password_hash,name,role,status)
                values('mapping-admin@example.test','unused-mock-password','관리자 회귀','ADMIN','ACTIVE') returning id
                """, Long.class);
        site = jdbc.queryForObject("""
                insert into site(org_id,name,geom,industry_code)
                values(?,'보존할 사업장',ST_SetSRID(ST_MakePoint(127,37.5),4326),'01110') returning id
                """, Long.class, org);
        jdbc.update("""
                insert into assessment(site_id,table_versions,radius_m,summary,input,spatial,site_input_revision,result_snapshot)
                values(?,(select jsonb_object_agg(kind,id) from table_version where active),ARRAY[500],
                       '{"historical":true}'::jsonb,'{"industryCode":"01110"}'::jsonb,'{}'::jsonb,0,
                       '{"legacyIsics":["0111","0112"]}'::jsonb)
                """, site);
        for (String format : List.of("PDF", "XLSX")) {
            jdbc.update("""
                    insert into report_snapshot(org_id,framework_code,format,status,data,site_id)
                    select ?,code,?,'DONE','{"historical":true,"isicCodes":"0111,0112"}'::jsonb,?
                    from framework order by code limit 1
                    """, org, format, site);
        }
        assertThat(rows("report_snapshot")).hasSize(2);
    }

    @AfterAll
    void clean() {
        assertThat(SCHEMA).matches("mapping_admin107_it_[a-f0-9]{32}");
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @Test
    void 미리보기는_전체_후보와_고유_수를_반환하고_DB를_바꾸지_않는다() throws Exception {
        var before = snapshot();
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(19, true, false);
        JsonNode result = json.readTree(mvc.perform(multipart(BASE)
                .file(file(bytes, "preview.xlsx")).param("label", "검증할 연계")
                .with(authentication(actor(MemberRole.ADMIN)))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        assertThat(result.path("valid").asBoolean()).isTrue();
        assertThat(result.path("applied").asBoolean()).isFalse();
        assertThat(result.path("versionId").isNull()).isTrue();
        assertThat(result.path("fileSha256").asString()).isEqualTo(sha(bytes));
        assertThat(result.path("rowCount").asInt()).isEqualTo(21);
        assertThat(result.path("candidateCount").asInt()).isEqualTo(20);
        assertThat(result.path("industryCount").asInt()).isEqualTo(2);
        assertThat(result.path("autoMappedCount").asInt()).isEqualTo(1);
        assertThat(result.path("requiresActivityDetailCount").asInt()).isEqualTo(1);
        assertThat(result.path("mappings").size()).isEqualTo(2);
        JsonNode multiple = null;
        for (JsonNode mapping : result.path("mappings")) if (mapping.path("code").asString().equals("01110")) multiple = mapping;
        assertThat(multiple).isNotNull();
        assertThat(multiple.path("candidates").size()).isEqualTo(19);
        assertThat(multiple.path("status").asString()).isEqualTo("REQUIRES_ACTIVITY_DETAIL");
        assertThat(multiple.path("mappedCode").isNull()).isTrue();
        assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = {"CORP", "CONSULTANT"})
    void 관리자_이외에는_미리보기_적용_이력_활성화를_거절한다(MemberRole role) throws Exception {
        var before = snapshot();
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(2, false, false);
        for (boolean apply : List.of(false, true)) {
            mvc.perform(multipart(BASE).file(file(bytes, "role.xlsx")).param("apply", Boolean.toString(apply))
                    .with(authentication(actor(role)))).andExpect(status().isForbidden());
        }
        mvc.perform(get(BASE + "/versions").with(authentication(actor(role)))).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/9999/activate").with(authentication(actor(role)))).andExpect(status().isForbidden());
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 익명은_관리자_경로에_401이다() throws Exception {
        var before = snapshot();
        mvc.perform(multipart(BASE).file(file(CompanyIndustryMappingFixtures.mapping(2, false, false), "anonymous.xlsx")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/versions")).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/9999/activate")).andExpect(status().isUnauthorized());
        assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"empty", "oversized", "extension", "damaged", "label"})
    void 잘못된_업로드는_400이며_원본과_경로를_노출하지_않는다(String kind, CapturedOutput output) throws Exception {
        var before = snapshot();
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(2, false, false);
        if (kind.equals("empty")) bytes = new byte[0];
        if (kind.equals("oversized")) bytes = new byte[10 * 1024 * 1024 + 1];
        if (kind.equals("damaged")) bytes = "PRIVATE_UPLOAD_BYTES_MARKER".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String name = "C:\\PRIVATE_UPLOAD_PATH_MARKER\\input." + (kind.equals("extension") ? "txt" : "xlsx");
        String body = mvc.perform(multipart(BASE).file(file(bytes, name)).param("apply", "true")
                .param("label", kind.equals("label") ? "PRIVATE_LABEL_MARKER\ninvalid" : "검증")
                .with(authentication(actor(MemberRole.ADMIN)))).andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("PRIVATE_UPLOAD_BYTES_MARKER", "PRIVATE_UPLOAD_PATH_MARKER", "PRIVATE_LABEL_MARKER");
        assertThat(json.readTree(body).path("code").asString()).isEqualTo("INDUSTRY_MAPPING_INVALID");
        assertThat(output).doesNotContain("PRIVATE_UPLOAD_BYTES_MARKER", "PRIVATE_UPLOAD_PATH_MARKER", "PRIVATE_LABEL_MARKER");
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 수식_셀은_안전한_오류로_미리보기와_적용을_거절한다(CapturedOutput output) throws Exception {
        byte[] normal = CompanyIndustryMappingFixtures.mapping(2, false, false);
        byte[] invalid;
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(normal)); var bytes = new java.io.ByteArrayOutputStream()) {
            workbook.getSheet("KSIC11_ISIC5_MASTER").getRow(1).getCell(4).setCellFormula("\"PRIVATE_FORMULA_MARKER\"");
            workbook.write(bytes);
            invalid = bytes.toByteArray();
        }
        var before = snapshot();
        for (boolean apply : List.of(false, true)) {
            JsonNode result = upload(invalid, "formula.xlsx", "검증", apply);
            assertThat(result.path("valid").asBoolean()).isFalse();
            assertThat(result.path("applied").asBoolean()).isFalse();
            assertThat(result.path("errors").isEmpty()).isFalse();
            assertThat(result.toString()).doesNotContain("PRIVATE_FORMULA_MARKER");
        }
        assertThat(output).doesNotContain("PRIVATE_FORMULA_MARKER");
        assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"numeric", "text"})
    void 존재하지_않는_영_코드는_미리보기와_적용을_거절하고_DB를_유지한다(String representation) throws Exception {
        byte[] normal = CompanyIndustryMappingFixtures.mapping(1, false, false);
        byte[] invalid;
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(normal)); var bytes = new java.io.ByteArrayOutputStream()) {
            var code = workbook.getSheet("KSIC11_ISIC5_MASTER").getRow(1).getCell(3);
            if (representation.equals("numeric")) code.setCellValue(0);
            else code.setCellValue("0000");
            // 후보 요약도 같은 값으로 바꿔 시트 간 불일치가 아닌 잘못된 코드 자체를 검증한다.
            workbook.getSheet("KSIC11_SUMMARY").getRow(1).getCell(3).setCellValue("0000");
            workbook.write(bytes);
            invalid = bytes.toByteArray();
        }
        var before = snapshot();
        for (boolean apply : List.of(false, true)) {
            JsonNode result = upload(invalid, "invalid-zero.xlsx", "잘못된 코드", apply);
            assertThat(result.path("valid").asBoolean()).isFalse();
            assertThat(result.path("applied").asBoolean()).isFalse();
            assertThat(result.path("versionId").isNull()).isTrue();
            assertThat(result.path("errors").isEmpty()).isFalse();
            assertThat(snapshot()).isEqualTo(before);
        }
    }

    @Test
    void 적용과_이전_활성화와_같은_파일_재등록은_버전_정체성과_압력_사업장_과거_결과를_보존한다() throws Exception {
        byte[] a = CompanyIndustryMappingFixtures.mapping(1, false, false);
        byte[] b = CompanyIndustryMappingFixtures.mapping(3, true, false);
        var preserved = preserved();
        long aId = upload(a, "C:\\private\\A.xlsx", "매핑 A", true).path("versionId").asLong();
        assertCurrent(aId, sha(a), List.of("9001"));
        JsonNode firstVersion = version(aId);
        long otherAdmin = anotherAdmin();
        assertThat(uploader(aId)).isEqualTo(admin);
        assertThat(firstVersion.path("fileName").asString()).isEqualTo("A.xlsx");
        assertThat(firstVersion.path("canActivate").asBoolean()).isTrue();
        assertThat(firstVersion.path("uploadedAt").asString()).isNotBlank();

        JsonNode alreadyActive = upload(a, "A-again.xlsx", "다른 관리자 재등록", true, actor(MemberRole.ADMIN, otherAdmin));
        assertThat(alreadyActive.path("applied").asBoolean()).isTrue();
        assertThat(alreadyActive.path("versionId").asLong()).isEqualTo(aId);
        assertThat(uploader(aId)).isEqualTo(admin);
        long bId = upload(b, "B.xlsx", "매핑 B", true, actor(MemberRole.ADMIN, otherAdmin)).path("versionId").asLong();
        assertThat(bId).isNotEqualTo(aId);
        assertThat(uploader(bId)).isEqualTo(otherAdmin);
        assertCurrent(bId, sha(b), List.of("9001", "9002", "9003"));
        assertThat(version(aId).path("active").asBoolean()).isFalse();
        assertThat(company.bootstrapMapping(mappingReader.read(new ByteArrayInputStream(a)), sha(a)).applied()).isFalse();
        assertCurrent(bId, sha(b), List.of("9001", "9002", "9003"));

        mvc.perform(post(BASE + "/{id}/activate", aId).with(authentication(actor(MemberRole.ADMIN, otherAdmin))))
                .andExpect(status().isOk());
        assertCurrent(aId, sha(a), List.of("9001"));
        assertThat(uploader(aId)).isEqualTo(admin);
        JsonNode repeated = upload(a, "renamed.xlsx", "다른 등록 이름", true, actor(MemberRole.ADMIN, otherAdmin));
        assertThat(repeated.path("versionId").asLong()).isEqualTo(aId);
        assertThat(repeated.path("label").asString()).isEqualTo("매핑 A");
        assertThat(repeated.path("applied").asBoolean()).isTrue();
        assertThat(uploader(aId)).isEqualTo(admin);
        assertThat(uploader(bId)).isEqualTo(otherAdmin);
        assertThat(countMappings()).isEqualTo(2);
        assertThat(version(aId).path("fileName").asString()).isEqualTo("A.xlsx");
        assertThat(preserved()).isEqualTo(preserved);
    }

    @Test
    void 구_정책의_복원불가_이력은_자동_복구하지_않고_실제_파일_재등록만_새_안전_버전을_만든다() throws Exception {
        byte[] a = CompanyIndustryMappingFixtures.mapping(1, false, false);
        byte[] b = CompanyIndustryMappingFixtures.mapping(3, false, false);
        long legacyId = upload(a, "A.xlsx", "구 자료", true).path("versionId").asLong();
        jdbc.update("update table_version set active=false,metadata=(metadata-'mapping_snapshot') || '{\"policy\":\"107-1\"}'::jsonb where id=?", legacyId);
        var inactiveLegacy = snapshot();
        mvc.perform(get("/api/v1/reference/industries").param("q", "01110")
                .with(authentication(actor(MemberRole.CORP)))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].isicCodes").value("0111, 0112"))
                .andExpect(jsonPath("$[0].multiIsic").value(true))
                .andExpect(jsonPath("$[0].industryMapping").value(nullValue()))
                .andExpect(jsonPath("$[0].candidates").isEmpty())
                .andExpect(jsonPath("$[0].mappingStatus").value("UNMAPPED"));
        mvc.perform(get("/api/v1/reference/industries/01110")
                .with(authentication(actor(MemberRole.CORP)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.isicCodes").value("0111, 0112"))
                .andExpect(jsonPath("$.multiIsic").value(true))
                .andExpect(jsonPath("$.industryMapping").value(nullValue()))
                .andExpect(jsonPath("$.candidates").isEmpty())
                .andExpect(jsonPath("$.mappingStatus").value("UNMAPPED"));
        assertThat(company.bootstrapMapping(mappingReader.read(new ByteArrayInputStream(a)), sha(a)).applied()).isFalse();
        assertThat(snapshot()).isEqualTo(inactiveLegacy);
        long current = upload(b, "B.xlsx", "현재 자료", true).path("versionId").asLong();
        String oldRow = jdbc.queryForObject("select to_jsonb(t)::text from table_version t where id=?", String.class, legacyId);
        assertThat(version(legacyId).path("canActivate").asBoolean()).isFalse();
        var before = snapshot();
        mvc.perform(post(BASE + "/{id}/activate", legacyId).with(authentication(actor(MemberRole.ADMIN))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INDUSTRY_MAPPING_CONFLICT"));
        assertThat(snapshot()).isEqualTo(before);
        assertThat(company.bootstrapMapping(mappingReader.read(new ByteArrayInputStream(a)), sha(a)).applied()).isFalse();
        assertCurrent(current, sha(b), List.of("9001", "9002", "9003"));

        long replacement = upload(a, "A-again.xlsx", "재검증한 자료", true).path("versionId").asLong();
        assertThat(replacement).isNotEqualTo(legacyId);
        assertThat(countMappings()).isEqualTo(3);
        assertCurrent(replacement, sha(a), List.of("9001"));
        assertThat(jdbc.queryForObject("select to_jsonb(t)::text from table_version t where id=?", String.class, legacyId))
                .isEqualTo(oldRow);
    }

    @Test
    void 비활성_A의_같은_파일을_수동_재등록하면_기존_A_버전으로_복원한다() throws Exception {
        byte[] a = CompanyIndustryMappingFixtures.mapping(1, false, false);
        byte[] b = CompanyIndustryMappingFixtures.mapping(3, false, false);
        long aId = upload(a, "A-first.xlsx", "처음 등록한 A", true).path("versionId").asLong();
        long otherAdmin = anotherAdmin();
        long bId = upload(b, "B.xlsx", "현재 B", true, actor(MemberRole.ADMIN, otherAdmin)).path("versionId").asLong();
        assertCurrent(bId, sha(b), List.of("9001", "9002", "9003"));
        var preserved = preserved();

        JsonNode restored = upload(a, "A-second.xlsx", "재등록 이름", true, actor(MemberRole.ADMIN, otherAdmin));

        assertThat(restored.path("applied").asBoolean()).isTrue();
        assertThat(restored.path("versionId").asLong()).isEqualTo(aId);
        assertThat(restored.path("label").asString()).isEqualTo("처음 등록한 A");
        assertCurrent(aId, sha(a), List.of("9001"));
        assertThat(version(aId).path("fileName").asString()).isEqualTo("A-first.xlsx");
        assertThat(version(bId).path("active").asBoolean()).isFalse();
        assertThat(uploader(aId)).isEqualTo(admin);
        assertThat(uploader(bId)).isEqualTo(otherAdmin);
        assertThat(countMappings()).isEqualTo(2);
        assertThat(preserved()).isEqualTo(preserved);
    }

    @Test
    void 기동_최초_등록자는_없으며_관리자가_같은_파일을_재등록해도_바꾸지_않는다() throws Exception {
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(1, false, false);
        var initial = company.bootstrapMapping(mappingReader.read(new ByteArrayInputStream(bytes)), sha(bytes));
        assertThat(initial.applied()).isTrue();
        long id = initial.versions().get("INDUSTRY_MAPPING");
        assertThat(uploader(id)).isNull();
        assertCurrent(id, sha(bytes), List.of("9001"));

        JsonNode repeated = upload(bytes, "bootstrap-again.xlsx", "관리자 재등록", true);

        assertThat(repeated.path("applied").asBoolean()).isTrue();
        assertThat(repeated.path("versionId").asLong()).isEqualTo(id);
        assertThat(uploader(id)).isNull();
        assertThat(countMappings()).isEqualTo(1);
    }

    @Test
    void 동시_같은_파일_등록은_한_버전으로_적용한다() throws Exception {
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(3, false, false);
        var preserved = preserved();
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var task = (java.util.concurrent.Callable<Long>) () -> {
                ready.countDown();
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return upload(bytes, "concurrent.xlsx", "같은 연계", true).path("versionId").asLong();
            };
            var first = pool.submit(task);
            var second = pool.submit(task);
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            long id = first.get(30, TimeUnit.SECONDS);
            assertThat(second.get(30, TimeUnit.SECONDS)).isEqualTo(id);
            assertThat(countMappings()).isEqualTo(1);
            assertCurrent(id, sha(bytes), List.of("9001", "9002", "9003"));
            assertThat(preserved()).isEqualTo(preserved);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void 이전_자료_복원과_활성_표시_변경_중_실패하면_모두_롤백한다() throws Exception {
        byte[] a = CompanyIndustryMappingFixtures.mapping(1, false, false);
        byte[] b = CompanyIndustryMappingFixtures.mapping(3, false, false);
        long aId = upload(a, "A.xlsx", "A", true).path("versionId").asLong();
        long bId = upload(b, "B.xlsx", "B", true).path("versionId").asLong();
        var before = snapshot();
        jdbc.execute("""
                CREATE FUNCTION mapping_admin107_abort() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
                    IF NEW.kind='INDUSTRY_MAPPING' AND NEW.id=%d AND NEW.active THEN
                        RAISE EXCEPTION 'synthetic-activation-failure';
                    END IF;
                    RETURN NEW;
                END $$
                """.formatted(aId));
        jdbc.execute("CREATE TRIGGER mapping_admin107_abort BEFORE UPDATE ON table_version FOR EACH ROW EXECUTE FUNCTION mapping_admin107_abort()");
        try {
            String body = mvc.perform(post(BASE + "/{id}/activate", aId).with(authentication(actor(MemberRole.ADMIN))))
                    .andExpect(status().isServiceUnavailable()).andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain("synthetic-activation-failure", "INSERT", "UPDATE");
            assertThat(snapshot()).isEqualTo(before);
            assertCurrent(bId, sha(b), List.of("9001", "9002", "9003"));
        } finally {
            jdbc.execute("DROP TRIGGER mapping_admin107_abort ON table_version");
            jdbc.execute("DROP FUNCTION mapping_admin107_abort()");
        }
        mvc.perform(post(BASE + "/{id}/activate", aId).with(authentication(actor(MemberRole.ADMIN))))
                .andExpect(status().isOk());
        assertCurrent(aId, sha(a), List.of("9001"));
    }

    @Test
    void 없는_이력은_404이며_현재_자료를_유지한다() throws Exception {
        var before = snapshot();
        mvc.perform(post(BASE + "/999999/activate").with(authentication(actor(MemberRole.ADMIN))))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("INDUSTRY_MAPPING_NOT_FOUND"));
        assertThat(snapshot()).isEqualTo(before);
    }

    private JsonNode upload(byte[] bytes, String name, String label, boolean apply) throws Exception {
        return upload(bytes, name, label, apply, actor(MemberRole.ADMIN));
    }

    private JsonNode upload(byte[] bytes, String name, String label, boolean apply, ActorAuthenticationToken actor) throws Exception {
        return json.readTree(mvc.perform(multipart(BASE).file(file(bytes, name)).param("label", label)
                .param("apply", Boolean.toString(apply)).with(authentication(actor)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode version(long id) throws Exception {
        JsonNode versions = json.readTree(mvc.perform(get(BASE + "/versions").with(authentication(actor(MemberRole.ADMIN))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (JsonNode version : versions) if (version.path("id").asLong() == id) return version;
        throw new AssertionError("Expected synthetic version is absent");
    }

    private void assertCurrent(long id, String hash, List<String> codes) throws Exception {
        JsonNode current = json.readTree(mvc.perform(get("/api/v1/reference/industries/01110")
                .with(authentication(actor(MemberRole.ADMIN)))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(current.path("isicCodes").asString()).isEqualTo("0111, 0112");
        assertThat(current.path("multiIsic").asBoolean()).isTrue();
        JsonNode mapping = current.path("industryMapping");
        assertThat(mapping.path("candidates").size()).isEqualTo(codes.size());
        for (int n = 0; n < codes.size(); n++) assertThat(mapping.path("candidates").get(n).path("code").asString()).isEqualTo(codes.get(n));
        assertThat(mapping.path("provenance").path("versionId").asLong()).isEqualTo(id);
        assertThat(mapping.path("provenance").path("fileSha256").asString()).isEqualTo(hash);
        assertThat(mapping.path("provenance").path("sources").path("isic").asString()).isEqualTo("ISIC Rev.5");
        assertThat(version(id).path("active").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from table_version where kind='INDUSTRY_MAPPING' and active", Integer.class)).isEqualTo(1);
    }

    private ActorAuthenticationToken actor(MemberRole role) {
        return actor(role, admin);
    }

    private ActorAuthenticationToken actor(MemberRole role, long id) {
        Jwt jwt = Jwt.withTokenValue("admin-mapping-test").header("alg", "none").subject(Long.toString(id)).build();
        return new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())),
                new Actor(id, role, role == MemberRole.CORP ? org : null));
    }

    private long anotherAdmin() {
        return jdbc.queryForObject("""
                insert into member(email,password_hash,name,role,status)
                values('mapping-admin-b@example.test','unused-mock-password','두 번째 관리자','ADMIN','ACTIVE') returning id
                """, Long.class);
    }

    private Long uploader(long id) {
        return jdbc.queryForObject("select uploaded_by from table_version where id=? and kind='INDUSTRY_MAPPING'", Long.class, id);
    }

    private static MockMultipartFile file(byte[] bytes, String name) {
        return new MockMultipartFile("file", name, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes);
    }

    private int countMappings() {
        return jdbc.queryForObject("select count(*) from table_version where kind='INDUSTRY_MAPPING'", Integer.class);
    }

    private List<String> rows(String table) {
        return jdbc.queryForList("select to_jsonb(t)::text from " + table + " t order by to_jsonb(t)::text", String.class);
    }

    private Map<String, List<String>> snapshot() {
        Map<String, List<String>> snapshot = new LinkedHashMap<>();
        for (String table : TABLES) snapshot.put(table, rows(table));
        return snapshot;
    }

    private Map<String, List<String>> preserved() {
        Map<String, List<String>> snapshot = new LinkedHashMap<>();
        for (String table : List.of("industry", "pressure_type", "pressure_level", "priority_matrix", "industry_pressure",
                "energy_source", "energy_source_pressure", "issue_activity", "indicator", "site", "assessment", "report_snapshot")) {
            snapshot.put(table, rows(table));
        }
        snapshot.put("pressure_versions", jdbc.queryForList("select to_jsonb(t)::text from table_version t where kind<>'INDUSTRY_MAPPING' order by id", String.class));
        return snapshot;
    }

    private static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
