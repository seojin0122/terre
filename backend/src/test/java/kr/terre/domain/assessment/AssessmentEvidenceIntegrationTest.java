package kr.terre.domain.assessment;

import kr.terre.global.security.actor.MemberRole;
import static org.assertj.core.api.Assertions.*;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import java.nio.file.Path;
import java.util.*;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.assessment.model.*;
import kr.terre.domain.assessment.model.IssuePriorityRules.*;
import kr.terre.domain.member.model.*;
import kr.terre.domain.species.application.NearbySpeciesService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.security.actor.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

/** 전용 DB의 합성 자료로 진단 응답·근거 저장·과거 결과 보존과 권한 회귀를 검증한다. */
@Tag("integration") @SpringBootTest @AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS) @DirtiesContext
class AssessmentEvidenceIntegrationTest {
    static final String SCHEMA="assessment_evidence_it_"+UUID.randomUUID().toString().replace("-","");
    static final Actor ADMIN=new Actor(1000,MemberRole.ADMIN,null);
    @Autowired JdbcTemplate db;
    @Autowired AssessmentService service;
    @Autowired NearbySpeciesService species;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean TokenStore tokens;
    @DynamicPropertySource static void isolate(DynamicPropertyRegistry p) {
        String url=System.getenv("SPRING_DATASOURCE_URL");
        if(url==null||!url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_tiles_test(?:\\?.*)?")) throw new IllegalStateException("전용 로컬·CI terre_tiles_test DB만 사용합니다.");
        p.add("spring.datasource.url",()->url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA+",public");
        p.add("spring.flyway.schemas",()->SCHEMA); p.add("spring.flyway.default-schema",()->SCHEMA);
        p.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
        p.add("terre.company-dir",()->Path.of("build",SCHEMA,"empty-company").toAbsolutePath().toString());
        p.add("terre.company-mapping-file",()->""); p.add("terre.admin-password",()->"");
    }
    static ActorAuthenticationToken token() {
        return new ActorAuthenticationToken(Jwt.withTokenValue("synthetic-review-only").header("alg","none").subject("1000").build(),
            List.of(new SimpleGrantedAuthority("ROLE_ADMIN")),ADMIN);
    }
    @BeforeEach void fixtures() {
        assertThat(db.queryForObject("select current_schema()",String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member,industry,pressure_type,energy_source,table_version,issue_type,activity_type,protected_kind,protected_area,admin_region,species CASCADE");
        db.update("INSERT INTO organization(id,name,contract_status) VALUES(100,'Synthetic','ACTIVE')");
        db.update("INSERT INTO member(id,email,password_hash,name,role,status) VALUES(1000,'review@example.test','unused','Synthetic','ADMIN','ACTIVE')");
        db.update("INSERT INTO industry(code,name,scheme,energy_mode) VALUES('35111','Synthetic industry','KSIC11','none')");
        db.update("INSERT INTO site(id,org_id,name,industry_code,geom,area_ha,process_text,scale_text,material_text) VALUES(1,100,'Synthetic site','35111',ST_SetSRID(ST_MakePoint(127,35),4326),2.5,'old process','old scale','old material')");
        db.update("INSERT INTO table_version(id,kind,label,active,data_version) VALUES(100,'INDUSTRY_PRESSURE','Synthetic',true,'review'),(200,'ISSUE_ACTIVITY','Synthetic',true,'review')");
        for(int i=1;i<=13;i++) {
            String c="P%02d".formatted(i);
            db.update("INSERT INTO pressure_type(code,name,driver,sort,scheme) VALUES(?,?,'Synthetic',?,'ENCORE')",c,c,i);
            db.update("INSERT INTO industry_pressure(version_id,industry_code,pressure_code,level,score) VALUES(100,'35111',?,'H',0.8)",c);
        }
        db.update("UPDATE pressure_level SET score=CASE code WHEN 'VH' THEN 5 WHEN 'H' THEN 4 WHEN 'M' THEN 3 WHEN 'L' THEN 2 WHEN 'VL' THEN 1 ELSE 0 END");
        db.update("UPDATE pressure_level SET label=code");
        db.update("UPDATE location_level SET score=CASE code WHEN 'HIGH' THEN 3 WHEN 'MID' THEN 2 ELSE 0 END");
        db.update("INSERT INTO activity_type(code,name,group_code,group_name,scheme) VALUES('A1','Synthetic','G','Synthetic','TEST')");
        issue("I_ACTIVE",1,"P01",200);
        db.update("INSERT INTO app_setting(key,value) VALUES ('plan.paywall_enabled','false'),('plan.free.issue_groups','FIRST'),('plan.free.issue_limit','3') ON CONFLICT(key) DO UPDATE SET value=EXCLUDED.value");
        SecurityContextHolder.getContext().setAuthentication(token());
    }
    void issue(String code,int sort,String pressure,long version) {
        db.update("INSERT INTO issue_type(code,name,pressure_codes,input_codes,scheme,sort) VALUES(?,?,ARRAY[?]::varchar[],ARRAY[]::varchar[],'TEST',?)",code,code,pressure,sort);
        db.update("INSERT INTO issue_activity(version_id,issue_code,activity_code,fit_score) VALUES(?,?,'A1',0.8)",version,code);
    }
    void area(double lat) {
        db.update("INSERT INTO protected_kind(code,name,sort,sensitive_area,color,default_on,is_public) VALUES('TEST','Synthetic',1,true,'#123456',true,true)");
        db.update("INSERT INTO protected_area(name,kind,geom,source) VALUES('Synthetic','TEST',ST_Multi(ST_MakeEnvelope(126.999,?,127.001,?,4326)),'Synthetic')",lat-0.001,lat+0.001);
    }
    String location(long id) {return db.queryForObject("SELECT spatial->>'locationLevel' FROM assessment WHERE id=?",String.class,id);}
    @AfterEach void clear(){ SecurityContextHolder.clearContext(); }
    @AfterAll void cleanup(){ db.execute("DROP SCHEMA "+SCHEMA+" CASCADE"); }

    @Test void valid_save_is_fresh_and_preserves_thirteen_pressure_rows() {
        long id=service.saveAssessment(ADMIN,1).id();
        assertThat(service.latest(ADMIN,1).orElseThrow().stale()).isFalse();
        assertThat(db.queryForObject("SELECT count(*) FROM pressure_result WHERE assessment_id=?",Long.class,id)).isEqualTo(13);
        assertThat(db.queryForObject("SELECT verification FROM pressure_result WHERE assessment_id=? LIMIT 1",String.class,id)).isEqualTo("PREDICTED");
    }

    @Test void automatic_evidence_keeps_real_content_and_replaces_old_content_on_rediagnosis() throws Exception {
        db.update("INSERT INTO framework(code,name,sort) VALUES('REV114','Review 114',991) ON CONFLICT(code) DO NOTHING");
        db.update("INSERT INTO indicator(id,framework_code,code,name,evidence_rule,sort,active,site_scoped) VALUES "
                + "(9101,'REV114','MAP-1','위치 분석','map',1,true,false),"
                + "(9102,'REV114','DIAG-1','확인 우선순위','diag',2,true,false),"
                + "(9103,'REV114','SITE-1','사업장 면적','site',3,true,false),"
                + "(9104,'REV114','CORP-1','기업 입력','corp',4,true,false)");
        area(35);
        long first = service.saveAssessment(ADMIN, 1).id();

        assertThat(db.queryForObject("SELECT value_text FROM evidence WHERE indicator_id=9101 AND origin_key='assessment'", String.class))
                .contains("위치 민감도");
        assertThat(db.queryForObject("SELECT value_text FROM evidence WHERE indicator_id=9102 AND origin_key='assessment'", String.class))
                .contains("우선 확인");
        assertThat(db.queryForObject("SELECT value_text FROM evidence WHERE indicator_id=9103 AND origin_key='assessment'", String.class))
                .contains("2.5 ha");
        assertThat(db.queryForObject("SELECT class FROM evidence WHERE indicator_id=9102 AND origin_key='assessment'", String.class))
                .isEqualTo("SECURED");

        db.update("INSERT INTO site(id,org_id,name,industry_code,geom) VALUES(2,100,'Second site','35111',ST_SetSRID(ST_MakePoint(127.1,35.1),4326))");
        var listResponse = mvc.perform(get("/api/v1/report/items").param("framework", "REV114")
                .param("org", "100").with(authentication(token()))).andReturn().getResponse();
        assertThat(listResponse.getStatus()).isEqualTo(200);
        var mapItem = json.readTree(listResponse.getContentAsString()).get(0);
        assertThat(mapItem.at("/id").asLong()).isEqualTo(9101);
        assertThat(mapItem.at("/evidenceClass").asString()).isEqualTo("SECURED");
        assertThat(mapItem.at("/status").asString()).isEqualTo("unmet");
        assertThat(mapItem.at("/evidence").isNull()).isTrue();
        assertThat(mapItem.at("/sites/0/siteId").asLong()).isEqualTo(1);
        assertThat(mapItem.at("/sites/0/status").asString()).isEqualTo("met");
        assertThat(mapItem.at("/sites/0/evidence/valueText").asString()).contains("위치 민감도");
        assertThat(mapItem.at("/sites/1/siteId").asLong()).isEqualTo(2);
        assertThat(mapItem.at("/sites/1/status").asString()).isEqualTo("unmet");
        SecurityContextHolder.getContext().setAuthentication(token());

        // 기존 자동 행에 과거 문장과 출처가 있어도 재진단은 모든 생성 칸을 새 값으로 바꾼다.
        db.update("UPDATE evidence SET value_text='OLD DIAGNOSIS TEXT',source_label='OLD SOURCE' "
                + "WHERE indicator_id=9102 AND origin_key='assessment'");
        db.update("INSERT INTO evidence(org_id,indicator_id,value_text,source_kind,source_label,confidence,verification,class,origin_key,updated_at) "
                + "VALUES(100,9104,'기업 수동 입력','MANUAL','기업','MEDIUM','PREDICTED','SECURED','manual',now())");
        db.update("UPDATE site SET process_text='updated process' WHERE id=1");
        long second = service.saveAssessment(ADMIN, 1).id();
        assertThat(second).isNotEqualTo(first);
        assertThat(db.queryForObject("SELECT value_text FROM evidence WHERE indicator_id=9102 AND origin_key='assessment'", String.class))
                .doesNotContain("OLD DIAGNOSIS TEXT");
        assertThat(db.queryForObject("SELECT source_label FROM evidence WHERE indicator_id=9102 AND origin_key='assessment'", String.class))
                .doesNotContain("OLD SOURCE");
        assertThat(db.queryForObject("SELECT assessment_id FROM evidence WHERE indicator_id=9102 AND origin_key='assessment'", Long.class))
                .isEqualTo(second);

        // 지도 자료와 면적이 없어지면 해당 자동 행만 제거하고 기업 수동 입력은 보존한다.
        db.update("DELETE FROM protected_area");
        db.update("UPDATE site SET area_ha=NULL WHERE id=1");
        service.saveAssessment(ADMIN, 1);
        assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE indicator_id IN(9101,9103) AND origin_key='assessment'", Long.class))
                .isZero();
        assertThat(db.queryForObject("SELECT value_text FROM evidence WHERE indicator_id=9104 AND origin_key='manual'", String.class))
                .isEqualTo("기업 수동 입력");
    }
    @Test void rename_is_fresh_but_activity_edit_is_stale_without_rewriting_old_result() {
        long id=service.saveAssessment(ADMIN,1).id();
        var before=service.latest(ADMIN,1).orElseThrow().resultSnapshot();
        db.update("UPDATE site SET name='Renamed' WHERE id=1");
        assertThat(service.latest(ADMIN,1).orElseThrow().stale()).isFalse();
        db.update("UPDATE site SET process_text='new process' WHERE id=1");
        var after=service.latest(ADMIN,1).orElseThrow();
        assertThat(after.stale()).isTrue(); assertThat(after.id()).isEqualTo(id); assertThat(after.resultSnapshot()).isEqualTo(before);
    }
    @Test void no_previous_result_is_empty() { assertThat(service.latest(ADMIN,1)).isEmpty(); }
    @Test void other_organization_cannot_save() {
        var other=new Actor(1001,MemberRole.CORP,101L);
        SecurityContextHolder.getContext().setAuthentication(new ActorAuthenticationToken(Jwt.withTokenValue("synthetic").header("alg","none").subject("1001").build(),List.of(new SimpleGrantedAuthority("ROLE_CORP")),other));
        assertThatThrownBy(()->service.saveAssessment(other,1)).isInstanceOf(CustomException.class);
        assertThat(db.queryForObject("SELECT count(*) FROM assessment",Long.class)).isZero();
    }
    @Test void legacy_industry_is_rejected_before_save() {
        db.update("UPDATE industry SET scheme='LEGACY' WHERE code='35111'");
        assertThatThrownBy(()->service.saveAssessment(ADMIN,1)).isInstanceOf(CustomException.class);
    }
    @Test void missing_industry_should_be_validation_error_not_repository_exception() {
        db.update("UPDATE site SET industry_code=NULL WHERE id=1");
        assertThatThrownBy(()->service.saveAssessment(ADMIN,1)).isInstanceOf(CustomException.class);
    }
    @Test void removing_current_industry_should_still_allow_old_result() {
        long id=service.saveAssessment(ADMIN,1).id();
        db.update("UPDATE site SET industry_code=NULL WHERE id=1");
        var view=service.latest(ADMIN,1).orElseThrow();
        assertThat(view.id()).isEqualTo(id); assertThat(view.stale()).isTrue();
    }
    @Test void sensitive_area_inside_analysis_core_should_be_MID_even_beyond_hex_near() {
        area(35.018);
        long id=service.saveAssessment(ADMIN,1).id();
        assertThat(location(id)).isEqualTo("MID");
    }
    @Test void endangered_record_inside_core_should_make_location_HIGH() {
        db.update("INSERT INTO admin_region(code,name,full_name,level,source,geom) VALUES('R','Synthetic','Synthetic','EMD','Synthetic',ST_Multi(ST_MakeEnvelope(126,34,128,36,4326)))");
        db.update("INSERT INTO customer_project(id,org_id,region_code,start_month) VALUES(1,100,'R','2026-11')");
        db.update("INSERT INTO species(ktsn,korean_name,endangered_grade,source) VALUES('S1','Synthetic','I','Synthetic')");
        db.update("INSERT INTO species_observation(project_id,upload_no,row_no,species_name,ktsn,observed_on,observed_precision,geom) VALUES(1,1,1,'Synthetic','S1','2026-11-01','DAY',ST_SetSRID(ST_MakePoint(127,35),4326))");
        assertThat(species.summarize(35,127,List.of(5000)).counts().get(0).grade1()).isEqualTo(1);
        long id=service.saveAssessment(ADMIN,1).id();
        assertThat(location(id)).isEqualTo("HIGH");
    }
    @Test void only_active_issue_activity_catalog_should_be_used() {
        db.update("INSERT INTO table_version(id,kind,label,active) VALUES(201,'ISSUE_ACTIVITY','Inactive',false)");
        issue("I_OLD",2,"P01",201);
        long id=service.saveAssessment(ADMIN,1).id();
        var actual=db.queryForList("SELECT issue_code FROM issue_result WHERE assessment_id=? ORDER BY rank",String.class,id);
        assertThat(actual).containsExactly("I_ACTIVE");
    }
    @Test void rank_should_put_FIRST_before_REFERENCE() {
        db.update("UPDATE industry_pressure SET level='VL' WHERE pressure_code='P01'");
        issue("I_FIRST",2,"P02",200);
        long id=service.saveAssessment(ADMIN,1).id();
        var actual=db.queryForList("SELECT issue_code FROM issue_result WHERE assessment_id=? ORDER BY rank",String.class,id);
        assertThat(actual).containsExactly("I_FIRST","I_ACTIVE");
    }
    @Test void input_and_settings_should_capture_used_activity_and_thresholds() {
        long id=service.saveAssessment(ADMIN,1).id();
        var snapshot=json.readTree(db.queryForObject("SELECT jsonb_build_object('input',input,'settings',settings,'spatial',spatial)::text FROM assessment WHERE id=?",String.class,id));
        assertThat(snapshot.path("input").propertyNames()).contains("areaHa","processText","scaleText","materialText");
        assertThat(snapshot.path("settings").isObject()).isTrue();
        assertThat(service.latest(ADMIN,1).orElseThrow().summary()).containsKey("industry");
    }
    @Test void new_diagnosis_mapping_should_be_available_in_display_summary() {
        db.update("INSERT INTO table_version(id,kind,label,active,file_sha256,metadata) VALUES(300,'INDUSTRY_MAPPING','Synthetic mapping',true,?, '{\"source_versions\":{\"mapping\":\"synthetic\"}}'::jsonb)","a".repeat(64));
        long id=service.saveAssessment(ADMIN,1).id();
        var view=service.latest(ADMIN,1).orElseThrow();
        assertThat(view.input()).containsKey("industryMapping");
        @SuppressWarnings("unchecked") Map<String,Object> summary=(Map<String,Object>)view.summary().get("industry");
        assertThat(summary).containsKey("industryMapping");
    }
    @Test void strongest_linked_pressure_should_win_even_when_groups_tie() {
        var actual=IssuePriorityRules.classify(List.of(new PressureInput("P01","H",4),new PressureInput("P02","VH",5)),HexMapRules.Location.HIGH,3,Map.of(),new HexSettings(9,6,1,5,List.of(1d,3d,5d),10,5,4,3));
        assertThat(actual.pressureLevel()).isEqualTo("VH");
    }
    @Test void empty_linked_pressures_should_mean_NOT_RELEVANT_not_null() {
        var actual=IssuePriorityRules.classify(List.of(),HexMapRules.Location.ND,0,Map.of(),new HexSettings(9,6,1,5,List.of(1d,3d,5d),10,5,4,3));
        assertThat(actual).isNotNull(); assertThat(actual.group()).isEqualTo(HexMapRules.Group.NOT_RELEVANT);
    }
    @Test void diagnosis_http_entry_should_exist() throws Exception {
        var response=mvc.perform(post("/api/v1/sites/1/assessments").with(authentication(token()))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
    }
    @Test void latest_http_entry_should_return_204_when_no_assessment() throws Exception {
        var response=mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(token()))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(204);
    }

    @Test void nullable_pressure_driver_should_keep_post_and_latest_successful() throws Exception {
        db.update("UPDATE pressure_type SET driver=NULL WHERE code IN ('P01','P13')");
        var saved=httpSave(token());
        assertThat(saved.at("/pressures/0/driver").isNull()).isTrue();
        var response=mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(token()))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(json.readTree(response.getContentAsString()).at("/pressures/0/driver").isNull()).isTrue();
    }
    @Test void legacy_snapshot_without_display_metadata_should_not_use_current_reference() throws Exception {
        var saved=httpSave(token());
        db.update("UPDATE assessment SET result_snapshot=jsonb_set(result_snapshot-'tableVersions','{pressures}',(SELECT jsonb_agg(value-'driver') FROM jsonb_array_elements(result_snapshot->'pressures'))) WHERE id=?",saved.get("id").asLong());
        db.update("UPDATE pressure_type SET driver='Current replacement'");
        db.update("UPDATE table_version SET label='Current replacement'");
        var response=mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(token()))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        var body=json.readTree(response.getContentAsString());
        assertThat(body.at("/pressures/0/driver").isNull()).isTrue();
        assertThat(body.get("tableVersions").isArray()).isTrue();
        assertThat(body.get("tableVersions").size()).isZero();
    }
    @Test void free_open_preview_and_locked_latest_should_keep_saved_result_intact() throws Exception {
        db.update("UPDATE app_setting SET value='true' WHERE key='plan.paywall_enabled'");
        db.update("UPDATE app_setting SET value='1' WHERE key='plan.free.issue_limit'");
        var auth=corpToken();
        var saved=httpSave(auth);
        assertThat(saved.get("issueLimit").asInt()).isEqualTo(1);
        var row=saved.at("/issues/0");
        assertThat(row.get("locked").asBoolean()).isFalse();
        assertThat(row.get("name").asString()).isEqualTo("I_ACTIVE");
        for(String field:List.of("evidence","product","locationNote")) assertThat(row.hasNonNull(field)).as(field).isFalse();
        db.update("UPDATE app_setting SET value='0' WHERE key='plan.free.issue_limit'");
        var response=mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(auth))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        var locked=json.readTree(response.getContentAsString()).at("/issues/0");
        assertThat(locked.get("locked").asBoolean()).isTrue();
        for(String field:List.of("code","name","pressureLevel","noLocation","evidence")) assertThat(locked.has(field)).as(field).isFalse();
        assertThat(db.queryForObject("SELECT result_snapshot#>>'{issues,0,name}' FROM assessment WHERE id=?",String.class,saved.get("id").asLong())).isEqualTo("I_ACTIVE");
    }
    @Test void unlimited_evidence_should_preserve_linked_pressure_identity() throws Exception {
        db.update("UPDATE pressure_type SET name='Linked Pressure Synthetic' WHERE code='P01'");
        area(35.0);
        var result=httpSave(token());
        long id=result.get("id").asLong();
        assertThat(location(id)).isEqualTo("HIGH");
        String persisted=db.queryForObject("SELECT evidence::text FROM issue_result WHERE assessment_id=?",String.class,id);
        assertSoftly(s -> {
            s.assertThat(result.at("/issues/0/evidence").toString()).as("HTTP evidence keeps the linked pressure identity").contains("Linked Pressure Synthetic");
            s.assertThat(persisted).as("stored evidence keeps the linked pressure identity").contains("Linked Pressure Synthetic");
        });
    }
    @Test void pro_whole_free_and_consultant_should_keep_evidence_visible() throws Exception {
        var corp=corpToken();
        db.update("UPDATE app_setting SET value='true' WHERE key='plan.paywall_enabled'");
        db.update("UPDATE organization SET plan='PRO' WHERE id=100");
        var pro=httpSave(corp);
        assertThat(pro.at("/issues/0/evidence").isArray() && pro.at("/issues/0/evidence").size()>0).isTrue();
        assertThat(pro.get("issueLimit").isNull()).isTrue();
        db.update("UPDATE organization SET plan='FREE' WHERE id=100");
        db.update("UPDATE app_setting SET value='false' WHERE key='plan.paywall_enabled'");
        var free=httpSave(corp);
        assertThat(free.at("/issues/0/evidence").isArray() && free.at("/issues/0/evidence").size()>0).isTrue();
        assertThat(free.get("issueLimit").isNull()).isTrue();
        db.update("UPDATE app_setting SET value='true' WHERE key='plan.paywall_enabled'");
        db.update("INSERT INTO member(id,email,password_hash,name,role,status) VALUES(1002,'consultant-review@example.test','unused','Synthetic Consultant','CONSULTANT','ACTIVE')");
        var staff=new ActorAuthenticationToken(Jwt.withTokenValue("synthetic-consultant").header("alg","none").subject("1002").build(),
            List.of(new SimpleGrantedAuthority("ROLE_CONSULTANT")),new Actor(1002,MemberRole.CONSULTANT,null));
        var consultant=httpSave(staff);
        assertThat(consultant.at("/issues/0/evidence").isArray() && consultant.at("/issues/0/evidence").size()>0).isTrue();
        assertThat(consultant.get("issueLimit").isNull()).isTrue();
    }
    ActorAuthenticationToken corpToken() {
        db.update("INSERT INTO member(id,org_id,email,password_hash,name,role,status) VALUES(1001,100,'corp-review@example.test','unused','Synthetic CORP','CORP','ACTIVE')");
        return new ActorAuthenticationToken(Jwt.withTokenValue("synthetic-corp").header("alg","none").subject("1001").build(),
                List.of(new SimpleGrantedAuthority("ROLE_CORP")),new Actor(1001,MemberRole.CORP,100L));
    }
    tools.jackson.databind.JsonNode httpSave(ActorAuthenticationToken auth) throws Exception {
        var res=mvc.perform(post("/api/v1/sites/1/assessments").with(authentication(auth))).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(201);
        String body=res.getContentAsString();
        return json.readTree(body);
    }
    @Test void limited_http_response_should_hide_fields_and_use_actual_locked_contract() throws Exception {
        db.update("UPDATE app_setting SET value='true' WHERE key='plan.paywall_enabled'");
        db.update("UPDATE app_setting SET value='0' WHERE key='plan.free.issue_limit'");
        var result=httpSave(corpToken());
        var row=result.at("/issues/0");
        assertSoftly(s -> {
            s.assertThat(result.get("issueLimit").isIntegralNumber()).as("limited branch is active").isTrue(); s.assertThat(result.get("issueLimit").asInt()).isZero();
            s.assertThat(row.has("locked") && row.get("locked").asBoolean()).as("actual frontend reads locked, not open").isTrue();
            s.assertThat(row.has("rank")).as("locked row retains rank").isTrue();
            s.assertThat(row.has("name") && !row.get("name").isNull()).as("locked row omits private name").isFalse();
            s.assertThat(row.has("pressureLevel") && !row.get("pressureLevel").isNull()).as("locked row omits pressure detail").isFalse();
        });
    }
    @Test void unrestricted_http_response_should_keep_saved_evidence_and_site_identity() throws Exception {
        var result=httpSave(token());
        long id=result.get("id").asLong();
        assertThat(db.queryForObject("SELECT jsonb_array_length(evidence) FROM issue_result WHERE assessment_id=?",Integer.class,id)).isPositive();
        assertSoftly(s -> {
            s.assertThat(result.at("/issues/0/evidence").isArray() && result.at("/issues/0/evidence").size()>0)
                    .as("unrestricted response preserves actual saved issue evidence").isTrue();
            s.assertThat(result.at("/site/id").asLong()).as("frontend Assessment site identity").isEqualTo(1);
            s.assertThat(result.at("/site/orgId").asLong()).as("frontend Assessment organization identity").isEqualTo(100);
        });
    }
    @Test void latest_should_keep_original_version_labels_and_driver_after_reference_switch() throws Exception {
        db.update("UPDATE table_version SET label='Original version A' WHERE id=100");
        db.update("UPDATE pressure_type SET driver='Original driver A' WHERE code='P01'");
        var before=httpSave(token());
        db.update("UPDATE table_version SET active=false WHERE id=100");
        db.update("INSERT INTO table_version(id,kind,label,active,data_version) VALUES(101,'INDUSTRY_PRESSURE','New version B',true,'B')");
        db.update("INSERT INTO industry_pressure(version_id,industry_code,pressure_code,level,score) SELECT 101,'35111',code,'VL',0.1 FROM pressure_type");
        db.update("UPDATE pressure_type SET driver='New driver B' WHERE code='P01'");
        var res=mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(token()))).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        String body=res.getContentAsString();
        var after=json.readTree(body);
        assertSoftly(s -> {
            s.assertThat(after.get("id").asLong()).isEqualTo(before.get("id").asLong());
            s.assertThat(after.get("stale").asBoolean()).isFalse();
            s.assertThat(after.get("tableVersions")).as("original diagnosis version labels").isEqualTo(before.get("tableVersions"));
            s.assertThat(after.at("/pressures/0/driver").asString()).as("original pressure driver").isEqualTo("Original driver A");
            s.assertThat(after.at("/pressures/0/level")).isEqualTo(before.at("/pressures/0/level"));
        });
    }
    @Test void multi_activity_fact_already_preserved_in_catalog_should_not_be_forced_false() throws Exception {
        db.update("UPDATE industry SET encore_rows=2 WHERE code='35111'");
        var result=httpSave(token());
        assertThat(result.at("/summary/industry/multiActivity").asBoolean()).as("catalog already retains encore_rows=2").isTrue();
    }
    @Test void sensitive_area_outside_analysis_core_should_not_be_mid() {
        area(35.06);
        assertThat(location(service.saveAssessment(ADMIN,1).id())).isEqualTo("ND");
    }
    @Test void boundary_intersection_even_beyond_point_core_should_be_high() {
        area(35.06);
        db.update("UPDATE site SET boundary=ST_Multi(ST_MakeEnvelope(126.99,34.99,127.01,35.07,4326)) WHERE id=1");
        assertThat(location(service.saveAssessment(ADMIN,1).id())).isEqualTo("HIGH");
    }
    @Test void inactive_or_empty_issue_catalog_should_not_fall_back_to_all_issue_types() {
        db.update("UPDATE table_version SET active=false WHERE kind='ISSUE_ACTIVITY'");
        long first=service.saveAssessment(ADMIN,1).id();
        assertThat(db.queryForObject("SELECT count(*) FROM issue_result WHERE assessment_id=?",Long.class,first)).isZero();
        db.update("UPDATE table_version SET active=true WHERE id=200");
        db.update("DELETE FROM issue_activity WHERE version_id=200");
        long second=service.saveAssessment(ADMIN,1).id();
        assertThat(db.queryForObject("SELECT count(*) FROM issue_result WHERE assessment_id=?",Long.class,second)).isZero();
    }
    @Test void absent_linked_pressure_should_be_nd_not_silently_dropped() {
        var rows=IssuePriorityRules.classifyAll(List.of(new IssueDefinition("I","Synthetic",List.of("MISSING"))),
            List.of(),Map.of(),HexMapRules.Location.ND,0,Map.of(),new HexSettings(9,6,1,5,List.of(1d,3d,5d),10,5,4,3));
        assertThat(rows.get(0).priority().pressureLevel()).isEqualTo("ND");
        assertThat(rows.get(0).priority().group()).isEqualTo(HexMapRules.Group.INCALCULABLE);
    }
    @Test void http_missing_industry_and_foreign_site_should_keep_error_contracts() throws Exception {
        db.update("UPDATE site SET industry_code=NULL WHERE id=1");
        var bad=mvc.perform(post("/api/v1/sites/1/assessments").with(authentication(token()))).andReturn().getResponse();
        assertThat(bad.getStatus()).isEqualTo(400);
        assertThat(db.queryForObject("SELECT count(*) FROM assessment",Long.class)).isZero();
        var foreign=new ActorAuthenticationToken(Jwt.withTokenValue("synthetic-foreign").header("alg","none").subject("1002").build(),
                List.of(new SimpleGrantedAuthority("ROLE_CORP")),new Actor(1002,MemberRole.CORP,101L));
        assertThat(mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(foreign))).andReturn().getResponse().getStatus()).isEqualTo(404);
    }


    @Test void header_post_latest_and_rename_should_keep_resource_identity() throws Exception {
        var first=httpSave(token());
        assertThat(first.at("/site/name").asString()).isEqualTo("Synthetic site");
        db.update("UPDATE site SET name='Renamed resource' WHERE id=1");
        var res=mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(token()))).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        var latest=json.readTree(res.getContentAsString());
        assertThat(latest.at("/site/id").asLong()).isEqualTo(1);
        assertThat(latest.at("/site/orgId").asLong()).isEqualTo(100);
        assertThat(latest.at("/site/name").asString()).isEqualTo("Renamed resource");
        assertThat(latest.get("stale").asBoolean()).isFalse();
        assertThat(latest.get("issues")).isEqualTo(first.get("issues"));
    }

    @Test void consultant_without_org_should_get_resource_org_in_post_and_latest() throws Exception {
        db.update("INSERT INTO member(id,email,password_hash,name,role,status) VALUES(1002,'staff-header@example.test','unused','Staff','CONSULTANT','ACTIVE')");
        var staff=new ActorAuthenticationToken(Jwt.withTokenValue("staff").header("alg","none").subject("1002").build(),
            List.of(new SimpleGrantedAuthority("ROLE_CONSULTANT")),new Actor(1002,MemberRole.CONSULTANT,null));
        var created=httpSave(staff);
        var res=mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(staff))).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        var latest=json.readTree(res.getContentAsString());
        for(var body:List.of(created,latest)) {
            assertThat(body.at("/site/id").asLong()).isEqualTo(1);
            assertThat(body.at("/site/orgId").asLong()).isEqualTo(100);
            assertThat(body.at("/site/name").asString()).isEqualTo("Synthetic site");
        }
    }

    @Test void evidence_should_keep_all_linked_pressures_not_only_the_representative() throws Exception {
        db.update("UPDATE pressure_type SET name=CASE code WHEN 'P01' THEN 'Alpha linked pressure' WHEN 'P02' THEN 'Beta linked pressure' ELSE name END");
        db.update("UPDATE issue_type SET pressure_codes=ARRAY['P01','P02']::varchar[] WHERE code='I_ACTIVE'");
        db.update("UPDATE industry_pressure SET level='M' WHERE pressure_code='P02'");
        area(35.0);
        var body=httpSave(token());
        String stored=db.queryForObject("SELECT evidence::text FROM issue_result WHERE assessment_id=?",String.class,body.get("id").asLong());
        assertSoftly(s->{
            s.assertThat(body.at("/issues/0/evidence").toString()).contains("Alpha linked pressure","Beta linked pressure");
            s.assertThat(stored).contains("Alpha linked pressure","Beta linked pressure");
        });
    }

    @Test void evidence_should_freeze_existing_issue_location_note() throws Exception {
        db.update("UPDATE issue_type SET location_note='Synthetic downstream habitat note' WHERE code='I_ACTIVE'");
        area(35.0);
        var body=httpSave(token());
        String stored=db.queryForObject("SELECT evidence::text FROM issue_result WHERE assessment_id=?",String.class,body.get("id").asLong());
        assertSoftly(s->{
            s.assertThat(body.at("/issues/0/evidence").toString()).contains("Synthetic downstream habitat note");
            s.assertThat(stored).contains("Synthetic downstream habitat note");
        });
    }

    @Test void na_evidence_should_not_claim_no_links_when_a_linked_pressure_is_na() throws Exception {
        db.update("UPDATE pressure_type SET name='NA linked pressure' WHERE code='P01'");
        db.update("UPDATE industry_pressure SET level='NA',score=NULL WHERE pressure_code='P01'");
        var body=httpSave(token());
        String stored=db.queryForObject("SELECT evidence::text FROM issue_result WHERE assessment_id=?",String.class,body.get("id").asLong());
        assertThat(body.at("/issues/0/group").asString()).isEqualTo("NOT_RELEVANT");
        assertSoftly(s->{
            s.assertThat(body.at("/issues/0/evidence").toString()).contains("NA linked pressure").doesNotContain("연결된 압력이 없습니다");
            s.assertThat(stored).contains("NA linked pressure").doesNotContain("연결된 압력이 없습니다");
        });
    }

    @Test void nd_evidence_should_keep_linked_pressure_identity() throws Exception {
        db.update("UPDATE pressure_type SET name='ND linked pressure' WHERE code='P01'");
        db.update("UPDATE industry_pressure SET level='ND',score=NULL WHERE pressure_code='P01'");
        var body=httpSave(token());
        String stored=db.queryForObject("SELECT evidence::text FROM issue_result WHERE assessment_id=?",String.class,body.get("id").asLong());
        assertThat(body.at("/issues/0/group").asString()).isEqualTo("INCALCULABLE");
        assertSoftly(s->{
            s.assertThat(body.at("/issues/0/evidence").toString()).contains("ND linked pressure");
            s.assertThat(stored).contains("ND linked pressure");
        });
    }

    @Test void evidence_should_keep_both_used_score_operands_and_product() throws Exception {
        area(35.0);
        db.update("UPDATE pressure_level SET score=11 WHERE code='H'");
        db.update("UPDATE location_level SET score=7 WHERE code='HIGH'");
        var body=httpSave(token());
        String detail=body.at("/issues/0/evidence").toString();
        assertThat(detail).contains("11","7","77");
    }

    @Test void new_evidence_should_stay_frozen_after_reference_and_input_changes() throws Exception {
        area(35.0);
        db.update("UPDATE issue_type SET location_note='Original location note' WHERE code='I_ACTIVE'");
        var body=httpSave(token());
        assertThat(body.at("/issues/0/evidence").toString()).contains("Original location note");
        long id=body.get("id").asLong();
        String before=db.queryForObject("SELECT evidence::text FROM issue_result WHERE assessment_id=?",String.class,id);
        db.update("UPDATE pressure_type SET name='Changed later' WHERE code='P01'");
        db.update("UPDATE issue_type SET location_note='Changed later' WHERE code='I_ACTIVE'");
        db.update("UPDATE pressure_level SET label='Changed later',score=99 WHERE code='H'");
        db.update("UPDATE location_level SET score=99 WHERE code='HIGH'");
        db.update("UPDATE site SET process_text='Changed later' WHERE id=1");
        var res=mvc.perform(get("/api/v1/sites/1/assessments/latest").with(authentication(token()))).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        var latest=json.readTree(res.getContentAsString());
        assertThat(latest.get("stale").asBoolean()).isTrue();
        assertThat(latest.at("/issues/0/evidence")).isEqualTo(body.at("/issues/0/evidence"));
        assertThat(db.queryForObject("SELECT evidence::text FROM issue_result WHERE assessment_id=?",String.class,id)).isEqualTo(before);
    }


    @ParameterizedTest @ValueSource(strings={"NA","ND"})
    void na_nd_also_keep_the_issue_location_note(String level) throws Exception {
        db.update("UPDATE industry_pressure SET level=?,score=NULL WHERE pressure_code='P01'",level);
        db.update("UPDATE issue_type SET location_note='Reference location note' WHERE code='I_ACTIVE'");
        var body=httpSave(token());
        assertThat(body.at("/issues/0/evidence").toString()).contains("Reference location note");
        assertThat(db.queryForObject("SELECT evidence::text FROM issue_result WHERE assessment_id=?",
                String.class,body.get("id").asLong())).contains("Reference location note");
    }

    @Test void missing_pressure_result_is_recorded_as_nd_in_evidence() throws Exception {
        db.update("UPDATE issue_type SET pressure_codes=ARRAY['UNKNOWN']::varchar[] WHERE code='I_ACTIVE'");
        var body=httpSave(token());
        assertThat(body.at("/issues/0/group").asString()).isEqualTo("INCALCULABLE");
        assertThat(body.at("/issues/0/evidence").toString()).contains("UNKNOWN","ND");
    }

    @Test void empty_pressure_links_have_an_explicit_no_links_reason() throws Exception {
        db.update("UPDATE issue_type SET pressure_codes=ARRAY[]::varchar[] WHERE code='I_ACTIVE'");
        var body=httpSave(token());
        assertThat(body.at("/issues/0/group").asString()).isEqualTo("NOT_RELEVANT");
        assertThat(body.at("/issues/0/evidence").toString()).contains("연결된 압력이 없습니다");
    }

}
