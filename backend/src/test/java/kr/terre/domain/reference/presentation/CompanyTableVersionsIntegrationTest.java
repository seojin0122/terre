package kr.terre.domain.reference.presentation;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import kr.terre.domain.assessment.application.AssessmentReferenceService;
import kr.terre.domain.assessment.application.AssessmentSpeciesEvidenceService;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.reference.application.AdminCompanyTablesService;
import kr.terre.domain.reference.application.ApplyCompanyWorkbookService;
import kr.terre.domain.reference.application.ValidateCompanyWorkbookService;
import kr.terre.domain.reference.infrastructure.workbook.CompanyIndustryMappingFixtures;
import kr.terre.domain.reference.model.CompanyIndustryMappingReader;
import kr.terre.domain.reference.model.CompanyWorkbookFingerprint;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 합성 파일·진단 실행자와 별도 스키마로 적용·복원·두 계열 분리·과거 보존을 확인한다. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CompanyTableVersionsIntegrationTest {
    private static final String BASE = "/api/v1/admin/tables";
    private static final String SCHEMA = "table47_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final List<String> TABLES = List.of("report_snapshot", "assessment", "site", "evidence", "indicator_explanation", "upload", "upload_log", "member", "organization",
            "indicator", "industry_pressure", "energy_source_pressure", "issue_activity", "table_version", "industry_isic",
            "isic", "industry", "activity_type", "issue_type", "energy_source", "pressure_type");
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired ApplyCompanyWorkbookService company;
    @Autowired ValidateCompanyWorkbookService validator;
    @Autowired CompanyIndustryMappingReader mappingReader;
    @Autowired AdminCompanyTablesService adminService;
    @Autowired AssessmentReferenceService assessmentReferences;
    @Autowired AssessmentSpeciesEvidenceService speciesEvidence;
    @Autowired PlatformTransactionManager transactions;
    private byte[] original;
    private Map<String, Long> first;
    private long admin, org, site;

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry properties) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        Assumptions.assumeTrue(url != null && url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres)(?::\\d+)?/terre_(?:tiles|candidates)_test(?:\\?.*)?"), "격리 테스트 DB만 사용합니다");
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        properties.add("spring.datasource.hikari.connection-init-sql", () -> "SET search_path TO " + SCHEMA + ", public");
        properties.add("terre.company-dir", () -> "./build/" + SCHEMA + "/no-files");
        properties.add("terre.company-mapping-file", () -> "");
    }

    @BeforeEach
    void prepare() throws Exception {
        assertThat(db.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE " + String.join(",", TABLES.stream().map(t -> SCHEMA + "." + t).toList()) + " RESTART IDENTITY CASCADE");
        original = CompanyIndustryMappingFixtures.legacy(1);
        first = apply(original);
        admin = db.queryForObject("INSERT INTO member(email,password_hash,name,role,status) VALUES('tables47@example.test','unused','시험 관리자','ADMIN','ACTIVE') RETURNING id", Long.class);
        org = db.queryForObject("INSERT INTO organization(name,plan,contract_status) VALUES('합성 기업','FREE','ACTIVE') RETURNING id", Long.class);
        site = db.queryForObject("INSERT INTO site(org_id,name,industry_code,geom) VALUES(?,'합성 사업장','01110',ST_SetSRID(ST_MakePoint(127,37),4326)) RETURNING id", Long.class, org);
        db.update("UPDATE site SET activity_note='기존 활동 메모',process_text='기존 공정',scale_text='기존 규모',material_text='기존 원재료',energy_source='E01' WHERE id=?",site);
        long indicator=db.queryForObject("SELECT id FROM indicator ORDER BY id LIMIT 1",Long.class);
        db.update("""
                INSERT INTO evidence(org_id,site_id,indicator_id,value_text,source_kind,confidence,verification,class,updated_at,origin_key)
                VALUES(?,?,?,'기존 기업 입력','MANUAL','HIGH','VERIFIED','SECURED',now(),'manual')
                """,org,site,indicator);
        db.update("INSERT INTO indicator_explanation(org_id,site_id,indicator_id,kind,reason,updated_at) VALUES(?,?,?,'NOT_MEASURABLE','기존 이유',now())",org,site,indicator);
    }

    @AfterAll void cleanup() {
        assertThat(SCHEMA).matches("table47_it_[a-f0-9]{32}");
        db.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @Test void 미리보기는_적용하지_않고_확인_이력만_남긴다() throws Exception {
        var before = permanent();
        var out = upload(changed(2), "C:\\client\\preview.xlsx", "미리보기", false);
        assertThat(out.path("ok").asBoolean()).isTrue();
        assertThat(out.path("applied").asBoolean()).isFalse();
        assertThat(out.path("industries").asInt()).isEqualTo(2);
        assertThat(out.path("versions").size()).isZero();
        assertThat(permanent()).isEqualTo(before);
        assertThat(db.queryForObject("SELECT saved FROM upload_log", Boolean.class)).isFalse();
        assertThat(db.queryForObject("SELECT file_name FROM upload_log", String.class)).isEqualTo("preview.xlsx");
    }

    @Test void 새_적용은_올린_사람과_파일_버전_기준일_사용수를_조회한다() throws Exception {
        var bytes = changed(2);
        var out = upload(bytes, "C:\\client\\company.xlsx", "B 적용", true);
        assertThat(out.path("applied").asBoolean()).isTrue();
        assertThat(out.path("versions").size()).isEqualTo(3);
        long id = out.path("versions").path("INDUSTRY_PRESSURE").asLong();
        var version = version("INDUSTRY_PRESSURE", id);
        assertThat(version.path("label").asString()).isEqualTo("B 적용");
        assertThat(version.path("fileName").asString()).isEqualTo("company.xlsx");
        assertThat(version.path("uploadedBy").asString()).isEqualTo("시험 관리자");
        assertThat(version.path("dataVersion").asString()).isEqualTo("legacy-v2");
        assertThat(version.path("refDate").asString()).isEqualTo("2026-10-22");
        assertThat(version.path("canActivate").asBoolean()).isTrue();
        assertThat(version.path("fileSha256").asString()).isEqualTo(sha(bytes));
        diagnosis();
        assertThat(version("INDUSTRY_PRESSURE", id).path("usedBy").asLong()).isEqualTo(1);
        assertThat(db.queryForObject("SELECT saved FROM upload_log", Boolean.class)).isTrue();
    }

    @Test void 압력을_되돌리면_점수_판정표_발전원_업종과_ENCORE를_복원하고_ISIC5와_과거는_유지한다() throws Exception {
        mapping(3);
        diagnosis();
        var old = past();
        var pressure = pressureGlobals();
        var mapping = mappingState();
        var second = apply(changed(2));
        assertThat(pressureGlobals()).isNotEqualTo(pressure);
        activate("INDUSTRY_PRESSURE", first.get("INDUSTRY_PRESSURE"));
        assertThat(pressureGlobals()).isEqualTo(pressure);
        assertThat(mappingState()).isEqualTo(mapping);
        assertThat(past()).isEqualTo(old);
        assertThat(active("ISSUE_ACTIVITY")).isEqualTo(second.get("ISSUE_ACTIVITY"));
        assertThat(db.queryForObject("SELECT (metadata->'isic4_basis')::text FROM table_version WHERE kind='INDUSTRY_PRESSURE' AND active", String.class))
                .contains("fixture-encore-first").doesNotContain("updated-v2");
    }

    @Test void 활동을_되돌리면_설명과_이슈를_함께_복원하고_압력은_유지한다() throws Exception {
        var old = snapshot(List.of("issue_type", "activity_type"));
        var second = apply(changed(2));
        var pressure = pressureGlobals();
        assertThat(snapshot(List.of("issue_type", "activity_type"))).isNotEqualTo(old);
        activate("ISSUE_ACTIVITY", first.get("ISSUE_ACTIVITY"));
        assertThat(snapshot(List.of("issue_type", "activity_type"))).isEqualTo(old);
        assertThat(pressureGlobals()).isEqualTo(pressure);
        assertThat(active("INDUSTRY_PRESSURE")).isEqualTo(second.get("INDUSTRY_PRESSURE"));
    }

    @Test void ISIC5_적용과_복원은_압력_규칙_발전원과_과거를_유지한다() throws Exception {
        long one = mapping(1);
        diagnosis();
        var pressure = pressureState();
        var old = past();
        mapping(9);
        assertThat(candidateCount()).isEqualTo(10);
        company.activateMapping(one);
        assertThat(candidateCount()).isEqualTo(2);
        assertThat(pressureState()).isEqualTo(pressure);
        assertThat(past()).isEqualTo(old);
    }

    @Test void 같은_파일_재적용은_기존_번호와_최초_업로드_정보를_유지한다() throws Exception {
        byte[] second = changed(2);
        var applied = upload(second, "first-name.xlsx", "최초 이름", true);
        var versions = rows("table_version");
        var same = upload(second, "different.xlsx", "다른 요청 이름", true);
        assertThat(same.path("versions")).isEqualTo(applied.path("versions"));
        assertThat(same.path("label").asString()).isEqualTo("최초 이름");
        assertThat(rows("table_version")).isEqualTo(versions);
        activate("INDUSTRY_PRESSURE", first.get("INDUSTRY_PRESSURE"));
        int count = count("table_version");
        var repeated = upload(second, "other.xlsx", "바뀐 요청", true);
        assertThat(repeated.path("versions")).isEqualTo(applied.path("versions"));
        assertThat(repeated.path("label").asString()).isEqualTo("최초 이름");
        assertThat(count("table_version")).isEqualTo(count);
    }

    @Test void 재시작은_이미_본_파일로_관리자의_선택을_덮어쓰지_않는다() throws Exception {
        byte[] second = changed(2);
        apply(second);
        activate("INDUSTRY_PRESSURE", first.get("INDUSTRY_PRESSURE"));
        var before = permanent();
        assertThat(company.bootstrap(validator.validate(new ByteArrayInputStream(second)), sha(second)).applied()).isFalse();
        assertThat(company.bootstrap(validator.validate(new ByteArrayInputStream(original)), sha(original)).applied()).isFalse();
        assertThat(permanent()).isEqualTo(before);
    }

    @Test void 활성_구형_자료는_덮기_전에_기록하고_이미_지난_구형_자료는_복원하지_않는다() throws Exception {
        db.update("UPDATE table_version SET metadata=metadata-'rollback_snapshot'-'rollback_sha256'-'workbook_versions'");
        apply(changed(2));
        assertThat(version("INDUSTRY_PRESSURE", first.get("INDUSTRY_PRESSURE")).path("canActivate").asBoolean()).isTrue();
        activate("INDUSTRY_PRESSURE", first.get("INDUSTRY_PRESSURE"));
        long legacy = db.queryForObject("INSERT INTO table_version(kind,label,active) VALUES('INDUSTRY_PRESSURE','보존 근거 없는 과거',false) RETURNING id", Long.class);
        var before = permanent();
        mvc.perform(post(BASE + "/INDUSTRY_PRESSURE/versions/" + legacy + "/activate").with(authentication(actor(MemberRole.ADMIN))))
                .andExpect(status().isConflict());
        assertThat(permanent()).isEqualTo(before);
    }

    @Test void 손상된_복원_자료는_활성화하지_않고_현재_자료를_유지한다() throws Exception {
        apply(changed(2));
        long old = first.get("INDUSTRY_PRESSURE");
        db.update("UPDATE table_version SET metadata=jsonb_set(metadata,'{rollback_snapshot,tables,industry,0,energy_source}','\"UNKNOWN\"') WHERE id=?", old);
        var before = permanent();
        assertThat(version("INDUSTRY_PRESSURE", old).path("canActivate").asBoolean()).isFalse();
        mvc.perform(post(BASE + "/INDUSTRY_PRESSURE/versions/" + old + "/activate").with(authentication(actor(MemberRole.ADMIN))))
                .andExpect(status().isConflict());
        assertThat(permanent()).isEqualTo(before);
    }

    @Test void 다른_종류_없는_버전_공시_지표_직접_복원을_거절한다() throws Exception {
        var before = permanent();
        mvc.perform(post(BASE + "/INDUSTRY_PRESSURE/versions/" + first.get("ISSUE_ACTIVITY") + "/activate").with(authentication(actor(MemberRole.ADMIN)))).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/UNKNOWN/versions/1/activate").with(authentication(actor(MemberRole.ADMIN)))).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/FRAMEWORK_INDICATOR/versions/" + first.get("FRAMEWORK_INDICATOR") + "/activate").with(authentication(actor(MemberRole.ADMIN)))).andExpect(status().isBadRequest());
        activate("INDUSTRY_PRESSURE", first.get("INDUSTRY_PRESSURE"));
        assertThat(permanent()).isEqualTo(before);
    }

    @ParameterizedTest @EnumSource(value = MemberRole.class, names = {"CORP", "CONSULTANT"})
    void 관리자가_아니면_조회_적용_되돌리기를_거절한다(MemberRole role) throws Exception {
        var before = permanent();
        mvc.perform(get(BASE).with(authentication(actor(role)))).andExpect(status().isForbidden());
        mvc.perform(multipart(BASE + "/company").file(file(original, "input.xlsx")).with(authentication(actor(role)))).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/INDUSTRY_PRESSURE/versions/1/activate").with(authentication(actor(role)))).andExpect(status().isForbidden());
        assertThat(permanent()).isEqualTo(before);
        assertThat(count("upload_log")).isZero();
    }

    @Test void 비로그인은_접근하지_못한다() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(multipart(BASE + "/company").file(file(original, "input.xlsx"))).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/INDUSTRY_PRESSURE/versions/1/activate")).andExpect(status().isUnauthorized());
    }

    @Test void 검증_실패는_적용하지_않고_원문을_오류에_노출하지_않는다() throws Exception {
        byte[] bad;
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(original)); var output = new ByteArrayOutputStream()) {
            sheet(workbook, "02").getRow(1).getCell(0).setCellValue("PRIVATE_SYNTHETIC_BAD_CODE");
            workbook.write(output); bad = output.toByteArray();
        }
        var before = permanent();
        var result = upload(bad, "invalid.xlsx", "검사", true);
        assertThat(result.path("ok").asBoolean()).isFalse();
        assertThat(result.path("applied").asBoolean()).isFalse();
        assertThat(result.path("errors").toString()).doesNotContain("PRIVATE_SYNTHETIC_BAD_CODE");
        assertThat(permanent()).isEqualTo(before);
        assertThat(db.queryForObject("SELECT saved FROM upload_log", Boolean.class)).isFalse();
    }

    @Test void 적용_중간_실패는_규칙_카탈로그_버전을_모두_롤백한다() throws Exception {
        trigger("table_version", "IF NEW.kind='ISSUE_ACTIVITY' AND NEW.active THEN RAISE EXCEPTION 'private-synthetic-error'; END IF; RETURN NEW;");
        var before = permanent();
        try {
            mvc.perform(multipart(BASE + "/company").file(file(changed(2), "input.xlsx")).param("apply", "true").with(authentication(actor(MemberRole.ADMIN))))
                    .andExpect(status().isServiceUnavailable()).andExpect(content().string(not(containsString("private-synthetic-error"))));
            assertThat(permanent()).isEqualTo(before);
            assertThat(db.queryForObject("SELECT saved FROM upload_log", Boolean.class)).isFalse();
        } finally { dropTrigger("table_version"); }
    }

    @Test void 복원_중_행_누락도_전체를_롤백한다() throws Exception {
        apply(changed(2));
        trigger("pressure_level", "IF NEW.code='VH' THEN RETURN NULL; END IF; RETURN NEW;");
        var before = permanent();
        try {
            mvc.perform(post(BASE + "/INDUSTRY_PRESSURE/versions/" + first.get("INDUSTRY_PRESSURE") + "/activate").with(authentication(actor(MemberRole.ADMIN))))
                    .andExpect(status().isServiceUnavailable());
            assertThat(permanent()).isEqualTo(before);
        } finally { dropTrigger("pressure_level"); }
    }

    @Test void 동시_재적용은_같은_파일의_버전을_중복_생성하지_않는다() throws Exception {
        byte[] bytes = changed(2);
        int old = count("table_version");
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var tasks = java.util.stream.IntStream.range(0, 2).mapToObj(i -> pool.submit(() -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return upload(bytes, "concurrent.xlsx", "동시 적용", true);
            })).toList();
            start.countDown();
            for (var task : tasks) assertThat(task.get(30, TimeUnit.SECONDS).path("applied").asBoolean()).isTrue();
            assertThat(count("table_version")).isEqualTo(old + 3);
            assertThat(count("upload_log")).isEqualTo(2);
            assertThat(db.queryForObject("SELECT count(*) FROM table_version WHERE active AND kind<>'INDUSTRY_MAPPING'", Integer.class)).isEqualTo(3);
        } finally { pool.shutdownNow(); }
    }

    @Test void 새_진단은_선택한_유효_버전과_당시_값을_기록하고_과거는_유지한다() throws Exception {
        long mapping = mapping(3);
        long old = diagnosis();
        var past = past();
        var second = apply(changed(2));
        long latest = diagnosis();
        assertThat(json.readTree(db.queryForObject("SELECT table_versions::text FROM assessment WHERE id=?", String.class, old)).path("INDUSTRY_PRESSURE").asLong()).isEqualTo(first.get("INDUSTRY_PRESSURE"));
        var current = json.readTree(db.queryForObject("SELECT table_versions::text FROM assessment WHERE id=?", String.class, latest));
        assertThat(current.path("INDUSTRY_PRESSURE").asLong()).isEqualTo(second.get("INDUSTRY_PRESSURE"));
        assertThat(current.path("INDUSTRY_MAPPING").asLong()).isEqualTo(mapping);
        activate("INDUSTRY_PRESSURE", first.get("INDUSTRY_PRESSURE"));
        assertThat(rows("assessment").get(0)).isEqualTo(past.get("assessment").get(0));
        assertThat(rows("report_snapshot")).containsAll(past.get("report_snapshot"));
        assertThat(db.queryForObject("SELECT result_snapshot->>'activity' FROM assessment WHERE id=?", String.class, old)).isNotEqualTo(db.queryForObject("SELECT result_snapshot->>'activity' FROM assessment WHERE id=?", String.class, latest));
    }

    @Test void 과거_진단과_다른_트랜잭션의_준비값에_버전을_덮어쓰지_않는다() {
        long old = diagnosis();
        var before = past();
        var prepared = rr().execute(status -> assessmentReferences.prepare());
        assertThatThrownBy(() -> rr().execute(status -> { assessmentReferences.record(old, prepared); return null; }))
                .isInstanceOf(CustomException.class).extracting("errorCode").isEqualTo(ErrorCode.REFERENCE_VERSION_CONFLICT);
        assertThatThrownBy(() -> rr().execute(status -> { assessmentReferences.record(old, assessmentReferences.prepare()); return null; }))
                .isInstanceOf(CustomException.class);
        assertThat(past()).isEqualTo(before);
    }

    @Test void 진단_후속_실패는_버전_기록과_진단도_함께_롤백한다() {
        var before = past();
        assertThatThrownBy(() -> rr().execute(status -> { diagnosisInsideTransaction(); throw new IllegalStateException("합성 후속 단계 실패"); })).isInstanceOf(IllegalStateException.class);
        assertThat(past()).isEqualTo(before);
    }

    @Test void 실제_61번_신뢰도와_47번_버전을_같은_새_진단에_기록한다() {
        long id=diagnosis();
        var stored=json.readTree(db.queryForObject("SELECT to_jsonb(a)::text FROM assessment a WHERE id=?",String.class,id));
        assertThat(stored.path("table_versions").path("INDUSTRY_PRESSURE").asLong()).isEqualTo(first.get("INDUSTRY_PRESSURE"));
        assertThat(stored.path("summary").path("speciesEvidence").path("version").asInt()).isEqualTo(1);
        assertThat(stored.path("result_snapshot").path("species")).isEqualTo(stored.path("summary").path("speciesEvidence"));
    }

    @Test void 이전_파일_재적용은_공시_지표도_기존_번호로_복원한다() throws Exception {
        long mapping = mapping(4);
        diagnosis();
        var old = past();
        var indicators = rows("indicator");
        apply(changed(2));
        int versions = count("table_version");
        var result = upload(original,"old.xlsx","다른 요청 이름",true);
        assertThat(result.path("versions").path("FRAMEWORK_INDICATOR").asLong()).isEqualTo(first.get("FRAMEWORK_INDICATOR"));
        assertThat(rows("indicator")).isEqualTo(indicators);
        assertThat(count("table_version")).isEqualTo(versions);
        assertThat(active("INDUSTRY_MAPPING")).isEqualTo(mapping);
        assertThat(past()).isEqualTo(old);
    }

    @Test void 공시_화면코드를_근거항목으로_교체하면_기존_기업_수동입력을_이어준다() throws Exception {
        upload(manualWorkbook(2,"STR-A"),"old-manual.xlsx","이전 입력 항목",true);
        long oldId=db.queryForObject("SELECT id FROM indicator WHERE framework_code='TNFD' AND code='STR-A'",Long.class);
        db.update("""
                INSERT INTO evidence(org_id,indicator_id,value_text,source_kind,confidence,verification,class,updated_at,origin_key)
                VALUES(?,?,'승계할 기업 입력','MANUAL','HIGH','VERIFIED','SECURED',now(),'manual')
                """,org,oldId);
        var before=rows("evidence");
        byte[] next=manualWorkbook(3,"SYN_MANUAL_V3");
        upload(next,"new-manual.xlsx","새 입력 항목",true);
        long newId=db.queryForObject("SELECT id FROM indicator WHERE framework_code='TNFD' AND code='SYN_MANUAL_V3'",Long.class);
        assertThat(db.queryForList("SELECT value_text FROM evidence WHERE org_id=? AND indicator_id=? AND site_id IS NULL AND origin_key='manual'",String.class,org,newId))
                .containsExactly("승계할 기업 입력");
        assertThat(rows("evidence")).containsAll(before);
        upload(next,"same.xlsx","재적용",true);
        assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE org_id=? AND indicator_id=? AND site_id IS NULL AND origin_key='manual'",Integer.class,org,newId)).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"number","file"})
    void 숫자와_파일도_사업장_범위와_당시_출처를_유지해_승계한다(String type) throws Exception {
        upload(manualWorkbook(2,"STR-A",type,true),"old.xlsx","이전",true);
        long oldId=indicator("STR-A");
        Long uploadId=type.equals("file") ? db.queryForObject("INSERT INTO upload(org_id,file_name,storage_path,size_bytes) VALUES(?,'synthetic.txt','synthetic-test-only',1) RETURNING id",Long.class,org) : null;
        db.update("""
                INSERT INTO evidence(org_id,site_id,indicator_id,value_text,value_num,unit,upload_id,source_kind,source_label,confidence,verification,class,updated_at,origin_key)
                VALUES(?,?,?,?,?,?,?,'MANUAL','기존 합성 출처','MEDIUM','PREDICTED','SECURED',now(),'manual')
                """,org,site,oldId,type.equals("number")?"12.5 m3":null,type.equals("number")?new java.math.BigDecimal("12.5"):null,type.equals("number")?"m3":null,uploadId);
        var old=manualRow(oldId);
        upload(manualWorkbook(3,"NEW_TYPED",type,true),"new.xlsx","새 항목",true);
        var saved=manualRow(indicator("NEW_TYPED"));
        for(String key:List.of("org_id","site_id","value_text","value_num","unit","upload_id","source_kind","source_label","confidence","verification","class","updated_at"))
            assertThat(saved.get(key)).as(key).isEqualTo(old.get(key));
        assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE indicator_id=? AND site_id IS NULL",Integer.class,indicator("NEW_TYPED"))).isZero();
    }

    @Test void 새_항목에_이미_입력한_값은_이전_값으로_덮어쓰지_않는다() throws Exception {
        upload(manualWorkbook(2,"STR-A"),"old.xlsx","이전",true);
        long oldId=indicator("STR-A");
        long target=db.queryForObject("INSERT INTO indicator(framework_code,code,name,active,input_type,evidence_rule,site_scoped) VALUES('TNFD','EXISTING_TARGET','미리 준비한 항목',false,'text','corp',false) RETURNING id",Long.class);
        for(var entry:Map.of(oldId,"이전 입력",target,"새 항목에 직접 넣은 값").entrySet())
            db.update("INSERT INTO evidence(org_id,indicator_id,value_text,source_kind,confidence,verification,class,updated_at,origin_key) VALUES(?,?,?,'MANUAL','HIGH','VERIFIED','SECURED',now(),'manual')",org,entry.getKey(),entry.getValue());
        var before=manualRow(target);
        upload(manualWorkbook(3,"EXISTING_TARGET"),"new.xlsx","새 항목",true);
        assertThat(manualRow(target)).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(strings={"scope","type"})
    void 입력_범위나_방식이_다르면_수동입력을_임의로_옮기지_않는다(String mismatch) throws Exception {
        upload(manualWorkbook(2,"STR-A"),"old.xlsx","이전",true);
        long oldId=indicator("STR-A");
        db.update("INSERT INTO evidence(org_id,indicator_id,value_text,source_kind,confidence,verification,class,updated_at,origin_key) VALUES(?,?,'원래 기업 범위 입력','MANUAL','HIGH','VERIFIED','SECURED',now(),'manual')",org,oldId);
        var before=rows("evidence");
        upload(manualWorkbook(3,"DIFFERENT_TARGET",mismatch.equals("type")?"number":"text",mismatch.equals("scope")),"new.xlsx","새 항목",true);
        assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE indicator_id=?",Integer.class,indicator("DIFFERENT_TARGET"))).isZero();
        assertThat(rows("evidence")).isEqualTo(before);
    }

    @Test void 수동입력_승계_중_실패하면_대조표와_지표도_모두_롤백한다() throws Exception {
        upload(manualWorkbook(2,"STR-A"),"old.xlsx","이전",true);
        long oldId=indicator("STR-A");
        db.update("INSERT INTO evidence(org_id,indicator_id,value_text,source_kind,confidence,verification,class,updated_at,origin_key) VALUES(?,?,'승계 실패 확인','MANUAL','HIGH','VERIFIED','SECURED',now(),'manual')",org,oldId);
        trigger("evidence","IF NEW.indicator_id<>"+oldId+" AND NEW.value_text='승계 실패 확인' THEN RAISE EXCEPTION 'synthetic carry failure'; END IF; RETURN NEW;");
        var before=permanent();
        try {
            mvc.perform(multipart(BASE+"/company").file(file(manualWorkbook(3,"NEW_TARGET"),"new.xlsx")).param("apply","true").with(authentication(actor(MemberRole.ADMIN))))
                    .andExpect(status().isServiceUnavailable());
            assertThat(permanent()).isEqualTo(before);
        } finally { dropTrigger("evidence"); }
    }

    @Test void 선택_시트_승계도_처음_적용한_유효_자료로_복원한다() throws Exception {
        byte[] inherited;
        try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(changed(2)));var out=new ByteArrayOutputStream()) {
            for(String prefix:List.of("01","05")) workbook.removeSheetAt(workbook.getSheetIndex(sheet(workbook,prefix)));
            workbook.write(out); inherited=out.toByteArray();
        }
        var second=apply(inherited);
        var expected=pressureGlobals();
        apply(changed(3));
        int count=count("table_version");
        var restored=apply(inherited);
        assertThat(restored).isEqualTo(second);
        assertThat(pressureGlobals()).isEqualTo(expected);
        assertThat(count("table_version")).isEqualTo(count);
    }

    @ParameterizedTest @ValueSource(strings={"type","size","empty","label","control"})
    void 잘못된_파일과_라벨은_적용하지_않는다(String kind) throws Exception {
        byte[] bytes = kind.equals("size") ? new byte[AdminCompanyTablesService.MAX_BYTES+1] : kind.equals("empty") ? new byte[0] : original;
        String name = kind.equals("type") ? "input.csv" : kind.equals("control") ? "invalid\n.xlsx" : "input.xlsx";
        String label = kind.equals("label") ? "x".repeat(101) : "검사";
        var before = permanent();
        mvc.perform(multipart(BASE+"/company").file(file(bytes,name)).param("label",label).param("apply","true")
                .with(authentication(actor(MemberRole.ADMIN)))).andExpect(status().isBadRequest());
        assertThat(permanent()).isEqualTo(before);
    }

    @Test void 진단_준비_중_새_기준이_적용되어도_같은_읽기_시점으로_저장한다() throws Exception {
        byte[] bytes = changed(2);
        var pool = Executors.newSingleThreadExecutor();
        try {
            long old = rr().execute(status -> {
                var prepared = assessmentReferences.prepare();
                try { pool.submit(() -> apply(bytes)).get(30,TimeUnit.SECONDS); }
                catch(Exception e) { throw new RuntimeException(e); }
                long id = diagnosisInsideTransaction();
                assertThat(json.readTree(db.queryForObject("SELECT table_versions::text FROM assessment WHERE id=?",String.class,id))
                        .path("INDUSTRY_PRESSURE").asLong()).isEqualTo(prepared.versions().get("INDUSTRY_PRESSURE"));
                return id;
            });
            long latest = diagnosis();
            assertThat(db.queryForObject("SELECT result_snapshot::text FROM assessment WHERE id=?",String.class,old))
                    .isNotEqualTo(db.queryForObject("SELECT result_snapshot::text FROM assessment WHERE id=?",String.class,latest));
            assertThat(db.queryForObject("SELECT table_versions->>'INDUSTRY_PRESSURE' FROM assessment WHERE id=?",String.class,old))
                    .isEqualTo(first.get("INDUSTRY_PRESSURE").toString());
        } finally { pool.shutdownNow(); }
    }

    @Test void 압력과_ISIC5의_동시_적용도_각각의_결과를_유지한다() throws Exception {
        mapping(1); diagnosis(); var old=past();
        byte[] pressure=changed(2), mapping=CompanyIndustryMappingFixtures.mapping(8,false,false);
        var start=new CountDownLatch(1); var pool=Executors.newFixedThreadPool(2);
        try {
            var p=pool.submit(() -> { assertThat(start.await(10,TimeUnit.SECONDS)).isTrue(); return apply(pressure); });
            var m=pool.submit(() -> { assertThat(start.await(10,TimeUnit.SECONDS)).isTrue(); return company.applyMapping(mappingReader.read(new ByteArrayInputStream(mapping)),sha(mapping)).versions(); });
            start.countDown();
            assertThat(activeAfter(p.get(30,TimeUnit.SECONDS),"INDUSTRY_PRESSURE")).isTrue();
            assertThat(activeAfter(m.get(30,TimeUnit.SECONDS),"INDUSTRY_MAPPING")).isTrue();
            assertThat(candidateCount()).isEqualTo(9);
            assertThat(past()).isEqualTo(old);
        } finally { pool.shutdownNow(); }
    }

    @Test void 낮은_격리수준_읽기전용_또는_중복_기록을_거절한다() {
        var weak=new TransactionTemplate(transactions);
        assertThatThrownBy(() -> weak.execute(status -> assessmentReferences.prepare())).isInstanceOf(CustomException.class);
        var readOnly=rr(); readOnly.setReadOnly(true);
        assertThatThrownBy(() -> readOnly.execute(status -> assessmentReferences.prepare())).isInstanceOf(CustomException.class);
        var before=past();
        assertThatThrownBy(() -> rr().execute(status -> {
            var prepared=assessmentReferences.prepare();
            long id=db.queryForObject("INSERT INTO assessment(site_id,radius_m,summary,input,spatial) VALUES(?,ARRAY[500],'{}','{}','{}') RETURNING id",Long.class,site);
            assessmentReferences.record(id,prepared);
            assessmentReferences.record(id,prepared);
            return null;
        })).isInstanceOf(CustomException.class);
        assertThat(past()).isEqualTo(before);
    }

    private boolean activeAfter(Map<String,Long> versions,String kind) { return active(kind)==versions.get(kind); }

    private Map<String, Long> apply(byte[] bytes) { return company.apply(validator.validate(new ByteArrayInputStream(bytes)), sha(bytes)).versions(); }
    private long mapping(int candidates) throws Exception {
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(candidates, false, false);
        return company.applyMapping(mappingReader.read(new ByteArrayInputStream(bytes)), sha(bytes)).versions().get("INDUSTRY_MAPPING");
    }
    private JsonNode upload(byte[] bytes, String name, String label, boolean apply) throws Exception {
        return json.readTree(mvc.perform(multipart(BASE + "/company").file(file(bytes, name)).param("label", label)
                .param("apply", Boolean.toString(apply)).with(authentication(actor(MemberRole.ADMIN))))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse().getContentAsString());
    }
    private JsonNode version(String kind, long id) throws Exception {
        JsonNode out = json.readTree(mvc.perform(get(BASE).with(authentication(actor(MemberRole.ADMIN))))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse().getContentAsString());
        for (var table : out) if (table.path("kind").asString().equals(kind)) for (var version : table.path("versions")) if (version.path("id").asLong() == id) return version;
        throw new AssertionError("합성 버전이 없습니다");
    }
    private void activate(String kind, long id) throws Exception {
        mvc.perform(post(BASE + "/" + kind + "/versions/" + id + "/activate").with(authentication(actor(MemberRole.ADMIN))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(id));
    }
    private long active(String kind) { return db.queryForObject("SELECT id FROM table_version WHERE kind=? AND active", Long.class, kind); }
    private ActorAuthenticationToken actor(MemberRole role) {
        return new ActorAuthenticationToken(Jwt.withTokenValue("tables47-test").header("alg", "none").subject(Long.toString(admin)).build(),
                List.of(new SimpleGrantedAuthority("ROLE_" + role.name())), new Actor(admin, role, role == MemberRole.CORP ? org : null));
    }
    private static MockMultipartFile file(byte[] bytes, String name) { return new MockMultipartFile("file", name, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes); }
    private static String sha(byte[] bytes) { return CompanyWorkbookFingerprint.sha256(bytes); }
    private int count(String table) { return db.queryForObject("SELECT count(*) FROM " + table, Integer.class); }
    private int candidateCount() { return count("industry_isic"); }
    private List<String> rows(String table) { return db.queryForList("SELECT to_jsonb(t)::text FROM " + table + " t ORDER BY to_jsonb(t)::text", String.class); }
    private Map<String, List<String>> snapshot(List<String> tables) { Map<String,List<String>> out = new LinkedHashMap<>(); tables.forEach(t -> out.put(t,rows(t))); return out; }
    private Map<String, List<String>> permanent() {
        var out = snapshot(TABLES.stream().filter(t -> !t.equals("upload_log")).toList());
        out.putAll(snapshot(List.of("pressure_level", "location_level", "priority_matrix", "app_setting"))); return out;
    }
    private Map<String, List<String>> past() { return snapshot(List.of("site", "assessment", "report_snapshot", "evidence", "indicator_explanation", "upload")); }
    private Map<String, List<String>> pressureGlobals() { return snapshot(List.of("industry", "pressure_type", "pressure_level", "location_level", "priority_matrix", "energy_source", "app_setting")); }
    private Map<String, List<String>> pressureState() {
        var out = pressureGlobals(); out.putAll(snapshot(List.of("industry_pressure", "energy_source_pressure")));
        out.put("versions", db.queryForList("SELECT to_jsonb(v)::text FROM table_version v WHERE kind<>'INDUSTRY_MAPPING' ORDER BY id",String.class)); return out;
    }
    private Map<String, List<String>> mappingState() {
        var out = snapshot(List.of("isic", "industry_isic"));
        out.put("versions", db.queryForList("SELECT to_jsonb(v)::text FROM table_version v WHERE kind='INDUSTRY_MAPPING' ORDER BY id",String.class)); return out;
    }
    private void trigger(String table, String body) {
        db.execute("CREATE FUNCTION fail47() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN " + body + " END $$");
        db.execute("CREATE TRIGGER fail47 BEFORE INSERT OR UPDATE ON " + table + " FOR EACH ROW EXECUTE FUNCTION fail47()");
    }
    private void dropTrigger(String table) { db.execute("DROP TRIGGER fail47 ON " + table); db.execute("DROP FUNCTION fail47()"); }
    private TransactionTemplate rr() { var template = new TransactionTemplate(transactions); template.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ); return template; }
    private long diagnosis() { return rr().execute(status -> diagnosisInsideTransaction()); }
    private long diagnosisInsideTransaction() {
        var prepared = assessmentReferences.prepare();
        var evidence=speciesEvidence.prepare(37,127,List.of(500),500);
        long id = db.queryForObject("INSERT INTO assessment(site_id,radius_m,summary,input,spatial,settings,site_input_revision) VALUES(?,ARRAY[500],'{}','{\"industryCode\":\"01110\",\"activity\":\"기존 활동 입력\"}','{}',(SELECT jsonb_object_agg(key,value) FROM app_setting),(SELECT input_revision FROM site WHERE id=?)) RETURNING id",Long.class,site,site);
        assessmentReferences.record(id,prepared);
        speciesEvidence.save(id,evidence);
        String snapshot = db.queryForObject("""
                SELECT jsonb_build_object('versions',a.table_versions,'input',a.input,
                    'activity',(SELECT name FROM activity_type WHERE code='A01'),'species',a.summary->'speciesEvidence',
                    'pressures',(SELECT jsonb_agg(to_jsonb(p) ORDER BY pressure_code) FROM industry_pressure p
                        WHERE version_id=? AND industry_code='01110'),'settings',a.settings)::text
                FROM assessment a WHERE id=?
                """,String.class,prepared.versions().get("INDUSTRY_PRESSURE"),id);
        db.update("UPDATE assessment SET result_snapshot=?::jsonb WHERE id=?",snapshot,id);
        db.update("INSERT INTO report_snapshot(org_id,framework_code,format,status,data,site_id) VALUES(?,'TNFD','PDF','DONE',?::jsonb,?)",org,snapshot,site);
        return id;
    }
    private static Sheet sheet(XSSFWorkbook workbook, String prefix) { for (var sheet : workbook) if (sheet.getSheetName().startsWith(prefix+"_")) return sheet; throw new AssertionError(); }
    private static byte[] manualWorkbook(int revision,String code) throws Exception {
        return manualWorkbook(revision,code,"text",false);
    }
    private static byte[] manualWorkbook(int revision,String code,String type,boolean scoped) throws Exception {
        try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(CompanyIndustryMappingFixtures.legacy(revision)));var out=new ByteArrayOutputStream()) {
            var row=sheet(workbook,"07").getRow(1);
            row.getCell(2).setCellValue(code); row.getCell(4).setCellValue("기업입력");
            row.getCell(3).setCellValue(scoped?"사업장별 합성 입력":"기업 합성 입력");
            row.getCell(5).setCellValue(type); row.getCell(6).setCellValue("기업 입력");
            workbook.write(out); return out.toByteArray();
        }
    }
    private long indicator(String code) { return db.queryForObject("SELECT id FROM indicator WHERE framework_code='TNFD' AND code=?",Long.class,code); }
    private Map<String,Object> manualRow(long id) { return db.queryForMap("SELECT * FROM evidence WHERE indicator_id=? AND origin_key='manual'",id); }
    private static byte[] changed(int revision) throws Exception {
        byte[] base = CompanyIndustryMappingFixtures.updatedLegacy(revision, CompanyIndustryMappingFixtures.LegacyLinks.PRESENT);
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(base)); var out = new ByteArrayOutputStream()) {
            var codes = sheet(workbook,"01"); codes.getRow(2).getCell(1).setCellValue("변경 압력 "+revision);
            codes.getRow(17).getCell(2).setCellValue(6); codes.getRow(26).getCell(1).setCellValue(4);
            codes.getRow(32).getCell(1).setCellValue("확인(시험)");
            var industry = sheet(workbook,"02"); for (var cell : industry.getRow(0)) if(cell.getStringCellValue().equals("n_encore_rows")) industry.getRow(1).getCell(cell.getColumnIndex()).setCellValue(9);
            var energy=sheet(workbook,"05"); energy.getRow(1).getCell(1).setCellValue("변경 발전원 "+revision); energy.getRow(1).getCell(2).setCellValue("Changed energy "+revision);
            var issues=sheet(workbook,"06"); for(int row=1;row<=2;row++) { issues.getRow(row).getCell(1).setCellValue("변경 이슈 "+revision); issues.getRow(row).getCell(6).setCellValue("변경 활동 "+row+" v"+revision); }
            sheet(workbook,"07").getRow(1).getCell(3).setCellValue("변경 근거 "+revision);
            workbook.write(out); return out.toByteArray();
        }
    }
}
