package kr.terre.renewal.report;

import static org.assertj.core.api.Assertions.*;
import java.nio.file.Path;
import java.util.*;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.renewal.assess.AssessmentResultService;
import kr.terre.renewal.monitor.MonitoringService;
import kr.terre.renewal.monitor.dto.KpiRequest;
import kr.terre.renewal.monitor.dto.ValueRequest;
import kr.terre.renewal.report.dto.*;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Real Flyway/native tables in a disposable, uniquely named schema. No supplied/company documents or shared server. */
@Tag("integration") @SpringBootTest @org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc @DirtiesContext @TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RenewalWorkflowIntegrationTest {
    static final String SCHEMA="renewal_workflow_"+UUID.randomUUID().toString().replace("-","");
    static final Actor CORP=new Actor(1000,"CORP",100L,"PRO","workflow@example.invalid","검증 담당",false);
    @Autowired JdbcTemplate db;
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired tools.jackson.databind.ObjectMapper json;
    @Autowired EvidenceInputService input;
    @Autowired CoverageService coverage;
    @Autowired ReportService reports;
    @Autowired ExportService exports;
    @Autowired ReportController reportController;
    @Autowired AssessmentResultService assessments;
    @Autowired MonitoringService monitoring;
    @Autowired kr.terre.renewal.material.MaterialRepository materialRepository;
    @Autowired kr.terre.renewal.material.MaterialService materials;
    @Autowired kr.terre.renewal.material.LegacyDocumentService legacyDocuments;
    @Autowired kr.terre.domain.evidence.application.EvidenceInputService nativeInput;
    @Autowired kr.terre.domain.assessment.application.AssessmentActionService nativeActions;
    @MockitoBean TokenStore tokens;
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry p){
        String url=System.getenv("RENEWAL_WORKFLOW_TEST_URL");
        if(url==null)url=System.getenv("SPRING_DATASOURCE_URL");
        if(url==null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_(?:renewal|tiles)_test(?:\\?.*)?"))throw new IllegalStateException("Dedicated local/CI terre renewal or tiles test DB is required.");
        final String databaseUrl=url;
        p.add("spring.datasource.url",()->databaseUrl+(databaseUrl.contains("?")?"&":"?")+"currentSchema="+SCHEMA+",public");
        p.add("spring.flyway.schemas",()->SCHEMA);p.add("spring.flyway.default-schema",()->SCHEMA);
        p.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
        p.add("terre.company-dir",()->Path.of("build",SCHEMA,"empty-company").toAbsolutePath().toString());
        p.add("terre.company-mapping-file",()->"");p.add("terre.admin-password",()->"");
        p.add("terre.upload-dir",()->Path.of("build",SCHEMA,"uploads").toAbsolutePath().toString());
        p.add("renewal.enabled",()->true);
    }
    static void authenticate(Actor actor){
        SecurityContextHolder.getContext().setAuthentication(authenticationFor(actor));
    }
    static ActorAuthenticationToken authenticationFor(Actor actor){
        var nativeActor=actor.toNative();
        return new ActorAuthenticationToken(
                Jwt.withTokenValue("isolated-synthetic").header("alg","none").subject(Long.toString(actor.userId())).build(),
                List.of(new SimpleGrantedAuthority("ROLE_"+actor.role())),nativeActor);
    }
    @BeforeEach void fixtures(){
        assertThat(db.queryForObject("SELECT current_schema()",String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member,industry,indicator,table_version,pressure_type,issue_type,activity_type,admin_region,species CASCADE");
        db.update("INSERT INTO organization(id,name,contract_status,plan) VALUES(100,'Isolated company','ACTIVE','PRO'),(200,'Other company','ACTIVE','PRO')");
        db.update("INSERT INTO member(id,email,password_hash,name,role,status,org_id) VALUES(1000,'workflow@example.invalid','unused','검증 담당','CORP','ACTIVE',100),(1001,'other@example.invalid','unused','다른 기업','CORP','ACTIVE',200),(1002,'consultant@example.invalid','unused','검토 담당','CONSULTANT','ACTIVE',NULL)");
        db.update("INSERT INTO industry(code,name,scheme,energy_mode) VALUES('35111','검증 업종','KSIC11','none')");
        db.update("INSERT INTO site(id,org_id,name,industry_code,geom,area_ha) VALUES(1,100,'선택 사업장','35111',ST_SetSRID(ST_MakePoint(127,35),4326),1),(2,100,'제외 사업장','35111',ST_SetSRID(ST_MakePoint(127.1,35.1),4326),2),(3,200,'다른 기업 사업장','35111',ST_SetSRID(ST_MakePoint(127,35),4326),3)");
        db.update("INSERT INTO indicator(id,framework_code,code,name,evidence_rule,sort,active,site_scoped,input_type) VALUES(9101,'TNFD','TEST-SITE','사업장 숫자','corp',990,true,true,'number'),(9102,'TNFD','TEST-COMMON','기업 공통 글','corp',991,true,false,'text')");
        db.update("INSERT INTO app_setting(key,value) VALUES('plan.paywall_enabled','false') ON CONFLICT(key) DO UPDATE SET value='false'");
        authenticate(CORP);
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    @AfterAll void cleanup(){db.execute("DROP SCHEMA "+SCHEMA+" CASCADE");}
    @Test void noActiveSiteBlocksBothExportApisForBothRolesAndFormatsWithoutRemovingCommonEvidence()throws Exception{
        input.saveCorpInput(CORP,9102,new CorpInputRequest("사업장 삭제 뒤에도 남는 기업 공통 근거",null,false),100L,null);
        deleteSite(1);deleteSite(2);
        assertThat(db.queryForObject("SELECT count(*) FROM site WHERE org_id=100 AND deleted_at IS NOT NULL",Long.class)).isEqualTo(2);
        Actor consultant=new Actor(1002,"CONSULTANT",null,null,"consultant@example.invalid","검토 담당",false);
        for(Actor actor:List.of(CORP,consultant))for(boolean renewal:List.of(false,true))for(String format:List.of("PDF","XLSX")){
            createExport(actor,renewal,format,"")
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("REPORT_EXPORT_NO_SITE"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value("사업장을 먼저 등록해 주세요."));
        }
        // 대상 기업에 활성 사업장이 없어도 다른 기업의 선택·범위 사업장은 계속 404다.
        for(Actor actor:List.of(CORP,consultant)){
            createExport(actor,false,"PDF",",\"siteId\":3").andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
            createExport(actor,true,"PDF",",\"siteId\":3").andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
            createExport(actor,true,"XLSX",",\"scopeSiteId\":3").andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        }
        assertThat(db.queryForObject("SELECT count(*) FROM report_snapshot WHERE org_id=100",Long.class)).isZero();
        assertThat(db.queryForObject("SELECT value_text FROM evidence WHERE org_id=100 AND indicator_id=9102",String.class))
                .isEqualTo("사업장 삭제 뒤에도 남는 기업 공통 근거");
    }
    @Test void oneUndiagnosedSiteAllowsExportsAndLastSoftDeletionPreservesBothStoredFiles()throws Exception{
        input.saveCorpInput(CORP,9102,new CorpInputRequest("내보내기 당시 기업 공통 근거",null,false),100L,null);
        deleteSite(2);
        assertThat(db.queryForObject("SELECT count(*) FROM site WHERE org_id=100 AND deleted_at IS NULL",Long.class)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM assessment",Long.class)).isZero();
        var paths=new LinkedHashMap<Long,String>();
        for(boolean renewal:List.of(false,true)){
            var response=createExport(CORP,renewal,renewal?"PDF":"XLSX","")
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isAccepted()).andReturn().getResponse();
            long id=json.readTree(response.getContentAsString()).path("id").asLong();
            paths.put(id,(renewal?"/api/v1/renewal/reports/exports/":"/api/v1/report/exports/")+id);
        }
        var frozen=new LinkedHashMap<Long,String>();var bytes=new LinkedHashMap<Long,byte[]>();
        for(var entry:paths.entrySet()){
            long id=entry.getKey();long deadline=System.nanoTime()+20_000_000_000L;
            while(System.nanoTime()<deadline && !Set.of("DONE","FAILED").contains(exports.status(CORP,id).status()))Thread.sleep(50);
            assertThat(exports.status(CORP,id).status()).isEqualTo("DONE");
            frozen.put(id,db.queryForObject("SELECT data::text FROM report_snapshot WHERE id=?",String.class,id));
            bytes.put(id,readExportFile(entry.getValue()));
        }
        deleteSite(1);
        assertThat(db.queryForObject("SELECT count(*) FROM site WHERE org_id=100 AND deleted_at IS NULL",Long.class)).isZero();
        for(boolean renewal:List.of(false,true))createExport(CORP,renewal,"PDF","")
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        for(var entry:paths.entrySet()){
            long id=entry.getKey();
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(entry.getValue())
                    .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(authenticationFor(CORP))))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
            assertThat(readExportFile(entry.getValue())).containsExactly(bytes.get(id));
            assertThat(db.queryForObject("SELECT data::text FROM report_snapshot WHERE id=?",String.class,id)).isEqualTo(frozen.get(id));
        }
        assertThat(db.queryForObject("SELECT count(*) FROM report_snapshot WHERE org_id=100",Long.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(*) FROM site WHERE org_id=100 AND deleted_at IS NOT NULL",Long.class)).isEqualTo(2);
    }
    private void deleteSite(long id)throws Exception{
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/renewal/sites/"+id)
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(authenticationFor(CORP))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
    }
    private org.springframework.test.web.servlet.ResultActions createExport(Actor actor,boolean renewal,String format,String extra)throws Exception{
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(renewal?"/api/v1/renewal/reports/exports":"/api/v1/report/exports")
                .param(renewal?"orgId":"org","100").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"framework\":\"TNFD\",\"format\":\""+format+"\""+extra+"}")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(authenticationFor(actor))));
    }
    private byte[] readExportFile(String path)throws Exception{
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path+"/file")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(authenticationFor(CORP))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn().getResponse().getContentAsByteArray();
    }
    @Test void summaryHttpIncludesAllThreeClassCountsBeforeAnyEvidenceExists()throws Exception{
        var token=new ActorAuthenticationToken(Jwt.withTokenValue("isolated-http").header("alg","none").subject("1000").build(),
                List.of(new SimpleGrantedAuthority("ROLE_CORP")),CORP.toNative());
        var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/renewal/reports/summary")
                .param("framework","TNFD").with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(token)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.total").value(2))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.counts.SECURED").value(0))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.counts.OBTAINABLE").value(0))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.counts.CORP_INPUT").value(2))
                .andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain("NaN","Infinity");
    }
    @Test void nativeEvidenceRetainsZeroFileAndVerificationAndScopesAcrossSites(){
        db.update("INSERT INTO upload(id,org_id,file_name,storage_path,uploaded_at) VALUES(77,100,'근거.pdf','synthetic/missing-file.pdf',now())");
        input.saveCorpInput(CORP,9101,new CorpInputRequest(null,77L,false,java.math.BigDecimal.ZERO,"ha"),100L,1L);
        input.saveCorpInput(CORP,9102,new CorpInputRequest("기업 공통",null,false),100L,null);
        db.update("UPDATE evidence SET verification='VERIFIED' WHERE indicator_id=9101");
        input.saveCorpInput(CORP,9101,new CorpInputRequest(null,null,false,java.math.BigDecimal.ZERO,"ha"),100L,1L);
        assertThat(db.queryForObject("SELECT upload_id FROM evidence WHERE indicator_id=9101",Long.class)).isEqualTo(77);
        assertThat(db.queryForObject("SELECT verification FROM evidence WHERE indicator_id=9101",String.class)).isEqualTo("VERIFIED");
        assertThat(db.queryForObject("SELECT value_num FROM evidence WHERE indicator_id=9101",java.math.BigDecimal.class)).isEqualByComparingTo(java.math.BigDecimal.ZERO);
        var selected=coverage.indicators(CORP,100,"TNFD",1L);var organization=coverage.indicators(CORP,100,"TNFD",null);
        assertThat(selected.stream().filter(i->i.indicatorId()==9101).findFirst().orElseThrow().fulfilled()).isTrue();
        assertThat(organization.stream().filter(i->i.indicatorId()==9101).findFirst().orElseThrow().fulfilled()).isFalse();
        assertThat(selected.stream().filter(i->i.indicatorId()==9102).findFirst().orElseThrow().fulfilled()).isTrue();
        input.saveCorpInput(CORP,9101,new CorpInputRequest(null,null,true,java.math.BigDecimal.ZERO,"ha"),100L,1L);
        assertThat(db.queryForObject("SELECT upload_id FROM evidence WHERE indicator_id=9101",Long.class)).isNull();
    }
    @Test void scopedSnapshotAndRealPdfExportExcludeOtherSiteAndFreezeOriginalInput()throws Exception{
        db.update("INSERT INTO data_source(code,name,provider,license,as_of,used_for,url,sort) VALUES('WORKFLOW-CATALOG','검증 출처','검증 제공기관','CC BY 4.0','2026-11-10','검증 용도','https://example.invalid/source',999) ON CONFLICT(code) DO NOTHING");
        input.saveCorpInput(CORP,9102,new CorpInputRequest("내보내기 당시 근거",null,false),100L,null);
        var snapshot=reports.snapshot(CORP,"TNFD",100L,1L,null);
        assertThat(snapshot.get("sites").toString()).contains("선택 사업장").doesNotContain("제외 사업장");
        assertThat(snapshot.get("sources").toString()).contains("검증 출처","검증 제공기관","CC BY 4.0","2026-11-10","검증 용도","https://example.invalid/source");
        try(var workbook=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(new kr.terre.domain.report.infrastructure.export.ReportXlsxWriter().export(snapshot)))){
            StringBuilder text=new StringBuilder();for(var row:workbook.getSheet("출처"))for(var cell:row)text.append(cell.toString());
            assertThat(text.toString()).contains("검증 출처","검증 제공기관","CC BY 4.0","2026-11-10","검증 용도","https://example.invalid/source");
        }
        var job=exports.create(CORP,new ExportRequest("TNFD","PDF",null,null,1L),100L);
        long deadline=System.nanoTime()+20_000_000_000L;
        while(System.nanoTime()<deadline && !Set.of("DONE","FAILED").contains(exports.status(CORP,job.id()).status()))Thread.sleep(50);
        assertThat(exports.status(CORP,job.id()).status()).isEqualTo("DONE");
        db.update("UPDATE site SET name='나중 이름' WHERE id=1");
        input.saveCorpInput(CORP,9102,new CorpInputRequest("나중 변경 근거",null,false),100L,null);
        var file=exports.file(CORP,job.id());
        try(var reader=new com.lowagie.text.pdf.PdfReader(file.content())){
            var extractor=new com.lowagie.text.pdf.parser.PdfTextExtractor(reader);StringBuilder text=new StringBuilder();
            for(int i=1;i<=reader.getNumberOfPages();i++)text.append(extractor.getTextFromPage(i));
            assertThat(text.toString()).contains("선택 사업장","내보내기 당시 근거").doesNotContain("제외 사업장","나중 이름","나중 변경 근거");
            assertThat(text.toString()).contains("검증 제공기관","CC BY 4.0","https://example.invalid/source");
        }
        assertThat(file.fileName()).contains("사업장_선택_사업장");
    }
    @Test void otherCompanyCannotReadReportSiteOrEvidence(){
        Actor other=new Actor(1001,"CORP",200L,"PRO","other@example.invalid","다른 기업",false);authenticate(other);
        assertThatThrownBy(()->reports.summary(other,"TNFD",100L,1L)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->input.saveCorpInput(other,9101,new CorpInputRequest("1",null,false),100L,1L)).isInstanceOf(RuntimeException.class);
        assertThat(db.queryForObject("SELECT count(*) FROM evidence",Long.class)).isZero();
    }
    @Test void scopedCaptureDoesNotReadPrivateEvidenceFromAnUnselectedSite(){
        db.update("INSERT INTO upload(id,org_id,file_name,storage_path,uploaded_at) VALUES(77,100,'비공개 IBAT.pdf','synthetic/private.pdf',now())");
        db.update("INSERT INTO site_material(org_id,site_id,upload_id,type,reference_date,created_by,updated_by) VALUES(100,2,77,'IBAT',DATE '2026-11-10',1000,1000)");
        db.update("INSERT INTO evidence(org_id,site_id,indicator_id,value_num,unit,source_kind,source_label,upload_id,confidence,verification,class,origin_key,updated_at) VALUES(100,2,9101,1,'ha','MANUAL','비공개 IBAT 근거',77,'MEDIUM','PREDICTED','CORP_INPUT','manual',now())");
        db.update("UPDATE indicator SET crosswalk_esrs='E4-1' WHERE id=9101");
        Actor consultant=new Actor(1002,"CONSULTANT",null,null,"consultant@example.invalid","검토 담당",false);authenticate(consultant);
        assertThat(reports.snapshot(consultant,"TNFD",100L,1L,null).get("sites").toString()).contains("선택 사업장").doesNotContain("제외 사업장");
        assertThat(reportController.crosswalk(100L,1L)).anySatisfy(row->{assertThat(row.indicatorId()).isEqualTo(9101);assertThat(row.status()).isEqualTo("OPEN");});
        assertThatThrownBy(()->reports.snapshot(consultant,"TNFD",100L,null,null)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->reportController.crosswalk(100L,null)).isInstanceOf(RuntimeException.class);
    }
    @Test void diagnosisHistoryRetainsOldSnapshotAfterInputChanges(){
        db.update("INSERT INTO table_version(id,kind,label,active,data_version) VALUES(100,'INDUSTRY_PRESSURE','진단 기준',true,'workflow'),(200,'ISSUE_ACTIVITY','활동 기준',true,'workflow')");
        for(int i=1;i<=13;i++){String code="P%02d".formatted(i);db.update("INSERT INTO pressure_type(code,name,sort,scheme) VALUES(?,?,?,'ENCORE')",code,code,i);db.update("INSERT INTO industry_pressure(version_id,industry_code,pressure_code,level,score) VALUES(100,'35111',?,'H',0.8)",code);}
        db.update("INSERT INTO activity_type(code,name,group_code,group_name,scheme) VALUES('ACT-TEST','검증 보전활동','GROUP-TEST','검증 활동그룹','TEST')");
        db.update("INSERT INTO issue_type(code,name,pressure_codes,input_codes,scheme,sort) VALUES('ISSUE-TEST','검증 이슈',ARRAY['P01']::varchar[],ARRAY[]::varchar[],'TEST',1)");
        db.update("INSERT INTO issue_activity(version_id,issue_code,activity_code,fit_score) VALUES(200,'ISSUE-TEST','ACT-TEST',0.8)");
        db.update("INSERT INTO indicator(id,framework_code,code,name,evidence_rule,sort,active,site_scoped) VALUES(9103,'TNFD','TEST-DIAG','진단 근거','diag',992,true,false)");
        db.update("INSERT INTO admin_region(code,name,full_name,level,geom,source) VALUES('TESTREG','검증동','검증시 검증동','EMD',ST_Multi(ST_MakeEnvelope(126.9,34.9,127.2,35.2,4326)),'합성 경계')");
        db.update("INSERT INTO customer_project(id,org_id,region_code,start_month,created_by) VALUES(10,100,'TESTREG','2026-11',1002)");
        db.update("INSERT INTO species(ktsn,korean_name,scientific_name,endangered_grade,source) VALUES('10001','검증 종','Test species','I','합성 분류'),('10002','반경 밖 종','Outer species','II','합성 분류')");
        db.update("INSERT INTO species_observation(project_id,upload_no,row_no,species_name,ktsn,grade,observed_on,observed_precision,geom) VALUES(10,1,1,'검증 종','10001','I',DATE '2026-11-01','DAY',ST_SetSRID(ST_MakePoint(127,35),4326)),(10,1,2,'반경 밖 종','10002','II',DATE '2026-11-01','DAY',ST_SetSRID(ST_MakePoint(127.1,35),4326))");
        var result=assessments.diagnose(1,CORP);long id=((Number)result.get("id")).longValue();
        assertThat(((Number)assessments.latest(1,CORP).orElseThrow().get("id")).longValue()).isEqualTo(id);
        assertThat(((List<?>)result.get("pressures"))).hasSize(13);
        var actions=nativeActions.actions(CORP.toNative(),id,"priority");
        assertThat(actions.groups()).isNotEmpty();
        assertThat(actions.groups().toString()).contains("검증 보전활동");
        var report=reports.summary(CORP,"TNFD",100L,1L);
        var automatic=report.indicators().stream().filter(i->i.indicatorId()==9103).findFirst().orElseThrow();
        assertThat(automatic.fulfilled()).isTrue();assertThat(automatic.evidence()).anySatisfy(e->assertThat(e.origin()).isEqualTo("assessment"));
        assertThat(result.get("summary").toString()).contains("endangeredSpecies=[검증 종]","speciesLayerAvailable=true").doesNotContain("반경 밖 종");
        assertThat(result.get("species").toString()).doesNotContain("nearestM=0","withinRadiusM=1000");
        String frozen=db.queryForObject("SELECT result_snapshot::text FROM assessment WHERE id=?",String.class,id);
        assertThat(assessments.history(1,CORP)).hasSize(1);
        db.update("UPDATE site SET process_text='변경' WHERE id=1");
        db.update("UPDATE species SET korean_name='변경된 현재 이름',endangered_grade='II' WHERE ktsn='10001'");
        var past=assessments.get(id,CORP);
        assertThat(past.get("stale")).isEqualTo(true);assertThat(past.get("speciesGradeChanged")).isEqualTo(true);
        assertThat(past.get("summary").toString()).contains("endangeredSpecies=[검증 종]").doesNotContain("변경된 현재 이름");
        assertThat(db.queryForObject("SELECT result_snapshot::text FROM assessment WHERE id=?",String.class,id)).isEqualTo(frozen);
    }
    @Test void monitoringUsesNativeTablesAndUpdatesEvidenceWithoutPromotingVerification(){
        db.update("INSERT INTO admin_region(code,name,full_name,level,geom,source) VALUES('TESTREG','검증동','검증시 검증동','EMD',ST_Multi(ST_MakeEnvelope(126.9,34.9,127.2,35.2,4326)),'합성 경계')");
        db.update("INSERT INTO customer_project(id,org_id,region_code,start_month,created_by) VALUES(10,100,'TESTREG','2026-11',1002)");
        db.update("INSERT INTO indicator(id,framework_code,code,name,evidence_rule,sort,active) VALUES(9103,'TNFD','TEST-MONITOR','측정값','monitor',992,true)");
        Actor consultant=new Actor(1002,"CONSULTANT",null,null,"consultant@example.invalid","검토 담당",false);
        var request=new KpiRequest("면적","ha",null,new java.math.BigDecimal("100"),"2026-10",new java.math.BigDecimal("50"),"2026-12",List.of("TEST-MONITOR"),null);
        assertThatThrownBy(()->monitoring.create(CORP,10,request)).isInstanceOf(RuntimeException.class);
        authenticate(consultant);
        var kpi=monitoring.create(consultant,10,request);
        assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE indicator_id=9103",Long.class)).isZero();
        var measured=monitoring.putValue(consultant,kpi.id(),"2026-11",new ValueRequest(new java.math.BigDecimal("75"),"측정"));
        assertThat(measured.achievement()).isEqualTo(.5);
        assertThat(db.queryForObject("SELECT verification FROM evidence WHERE indicator_id=9103",String.class)).isEqualTo("PREDICTED");
        assertThat(db.queryForObject("SELECT value FROM monitoring_value WHERE kpi_id=?",java.math.BigDecimal.class,kpi.id())).isEqualByComparingTo("75");
        authenticate(CORP);
        assertThat(coverage.indicators(CORP,100,"TNFD",null).stream().filter(i->i.indicatorId()==9103).findFirst().orElseThrow().fulfilled()).isTrue();
        authenticate(consultant);db.update("UPDATE organization SET contract_status='NONE' WHERE id=100");
        assertThatThrownBy(()->monitoring.putValue(consultant,kpi.id(),"2026-11",new ValueRequest(java.math.BigDecimal.ZERO,null))).isInstanceOf(RuntimeException.class);
        assertThat(db.queryForObject("SELECT value FROM monitoring_value WHERE kpi_id=?",java.math.BigDecimal.class,kpi.id())).isEqualByComparingTo("75");
        db.update("UPDATE organization SET contract_status='ACTIVE' WHERE id=100");monitoring.delete(consultant,kpi.id());
        assertThat(db.queryForObject("SELECT count(*) FROM monitoring_value WHERE kpi_id=?",Long.class,kpi.id())).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM evidence WHERE indicator_id=9103",Long.class)).isZero();
    }
    @Test void removingAttachmentThroughNativeApiDoesNotLeaveFalseMaterialUseOrBlockMetadataDeletion(){
        db.update("INSERT INTO upload(id,org_id,file_name,storage_path,uploaded_at) VALUES(77,100,'문서.pdf','synthetic/source.pdf',now())");
        db.update("INSERT INTO rnw_material(id,org_id,site_id,kind,created_by) VALUES(9001,100,1,'DOCUMENT',1000)");
        db.update("INSERT INTO rnw_material_revision(id,material_id,revision_no,status,created_by) VALUES(9002,9001,1,'REGISTERED',1000)");
        db.update("INSERT INTO rnw_material_file(id,revision_id,role,file_name,mime,size_bytes,sha256,storage_path,upload_id) VALUES(9003,9002,'ORIGINAL','문서.pdf','application/pdf',4,?,'synthetic/source.pdf',77)","a".repeat(64));
        db.update("UPDATE rnw_material SET current_revision_id=9002 WHERE id=9001");
        input.saveCorpInput(CORP,9102,new CorpInputRequest("원문 근거",null,false,null,null,9003L,"12쪽"),100L,null);
        assertThat(materialRepository.evidenceUses(9001)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT source_label FROM evidence WHERE indicator_id=9102",String.class)).contains("문서.pdf","12쪽");
        nativeInput.saveEvidence(CORP.toNative(),9102,new kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand("파일 없는 글",null,null,null),100L,null);
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_evidence_source WHERE material_file_id=9003",Long.class)).isEqualTo(1);
        assertThat(materialRepository.evidenceUses(9001)).isZero();
        materialRepository.deleteMaterial(9001);
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_evidence_source WHERE material_file_id=9003",Long.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM upload WHERE id=77",Long.class)).isEqualTo(1);
    }

    void sourceUpload(long uploadId) {
        db.update("INSERT INTO upload(id,org_id,file_name,mime,size_bytes,storage_path,uploaded_at) VALUES(?,100,'문서.pdf','application/pdf',4,?,now())",
                uploadId,"synthetic/source-"+uploadId+".pdf");
    }
    void sourceMaterial(long materialId, long siteId) {
        db.update("INSERT INTO rnw_material(id,org_id,site_id,kind,created_by) VALUES(?,100,?,'DOCUMENT',1000)",materialId,siteId);
    }
    void sourceRevision(long materialId, long revisionId, int revisionNo, long fileId, long uploadId) {
        db.update("INSERT INTO rnw_material_revision(id,material_id,revision_no,status,created_by) VALUES(?,?,?,'REGISTERED',1000)",revisionId,materialId,revisionNo);
        db.update("INSERT INTO rnw_material_file(id,revision_id,role,file_name,mime,size_bytes,sha256,storage_path,upload_id) VALUES(?,?,'ORIGINAL','문서.pdf','application/pdf',4,?,?,?)",
                fileId,revisionId,"a".repeat(64),"synthetic/source-"+uploadId+".pdf",uploadId);
        db.update("UPDATE rnw_material SET current_revision_id=? WHERE id=?",revisionId,materialId);
    }
    EvidenceItem commonSource() {
        return coverage.indicators(CORP,100,"TNFD",null).stream().filter(i->i.indicatorId()==9102).findFirst().orElseThrow().evidence().get(0);
    }

    @Test void documentAndDisclosureKeepExactPastRevisionAndDiscardStalePageAttribution() throws Exception {
        sourceUpload(77);sourceUpload(78);sourceMaterial(9001,1);
        sourceRevision(9001,9002,1,9003,77);sourceRevision(9001,9004,2,9005,78);
        input.saveCorpInput(CORP,9102,new CorpInputRequest("원문 근거",null,false,null,null,9003L,"12쪽"),100L,null);
        var evidence=commonSource();
        assertThat(evidence.materialId()).isEqualTo(9001);
        assertThat(evidence.materialFileId()).isEqualTo(9003);
        assertThat(evidence.materialRevisionNo()).isEqualTo(1);
        assertThat(evidence.pageRef()).isEqualTo("12쪽");
        var document=materials.detail(CORP,9001,null);
        assertThat(document.revisionNo()).isEqualTo(2);
        assertThat(document.files().get(0).uploadId()).isEqualTo(78);
        assertThat(document.evidenceLinks()).containsExactly(new kr.terre.renewal.material.MaterialViews.EvidenceLink(
                9102,"TEST-COMMON","기업 공통 글","TNFD",null,null,9003,"12쪽"));
        assertThat(materials.detail(CORP,9001,1).evidenceLinks()).isEqualTo(document.evidenceLinks());
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/renewal/site-materials/9001")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(authentication)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.files[0].uploadId").value(78))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.evidenceLinks[0].fileId").value(9003))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.evidenceLinks[0].pageRef").value("12쪽"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/renewal/reports/summary")
                .param("framework","TNFD")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(authentication)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.indicators[?(@.indicatorId == 9102)].evidence[0].materialId").value(9001))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.indicators[?(@.indicatorId == 9102)].evidence[0].materialFileId").value(9003))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.indicators[?(@.indicatorId == 9102)].evidence[0].materialRevisionNo").value(1));

        nativeInput.saveEvidence(CORP.toNative(),9102,new kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand("바꾼 첨부",null,null,78L),100L,null);
        assertThat(db.queryForObject("SELECT upload_id FROM rnw_evidence_source WHERE indicator_id=9102",Long.class)).isEqualTo(77);
        var changed=commonSource();
        assertThat(changed.materialFileId()).isEqualTo(9005);
        assertThat(changed.materialRevisionNo()).isEqualTo(2);
        assertThat(changed.pageRef()).isNull();
        assertThat(materials.detail(CORP,9001,null).evidenceLinks()).extracting(kr.terre.renewal.material.MaterialViews.EvidenceLink::fileId).containsExactly(9005L);

        nativeInput.saveEvidence(CORP.toNative(),9102,new kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand("첨부 제거",null,null,null),100L,null);
        assertThat(materials.detail(CORP,9001,null).evidenceLinks()).isEmpty();
        assertThat(commonSource().materialId()).isNull();
        assertThat(db.queryForObject("SELECT count(*) FROM upload WHERE id IN(77,78)",Integer.class)).isEqualTo(2);
    }

    @Test void legacyUploadMapsOnlyUnambiguousMaterialAndExplicitSourceWinsAcrossKeptFiles() {
        sourceUpload(77);sourceMaterial(9001,1);
        sourceRevision(9001,9002,1,9003,77);sourceRevision(9001,9004,2,9005,77);
        nativeInput.saveEvidence(CORP.toNative(),9102,new kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand("옛 첨부",null,null,77L),100L,null);
        assertThat(commonSource().materialFileId()).isEqualTo(9003);
        assertThat(commonSource().materialRevisionNo()).isEqualTo(1);

        sourceMaterial(9011,2);sourceRevision(9011,9012,1,9013,77);
        assertThat(commonSource().materialId()).isNull();
        assertThat(materials.detail(CORP,9001,null).evidenceLinks()).isEmpty();
        assertThat(materials.detail(CORP,9011,null).evidenceLinks()).isEmpty();

        input.saveCorpInput(CORP,9102,new CorpInputRequest("명시한 파일",null,false,null,null,9005L,"7쪽"),100L,null);
        assertThat(commonSource().materialFileId()).isEqualTo(9005);
        assertThat(commonSource().materialRevisionNo()).isEqualTo(2);
        assertThat(commonSource().pageRef()).isEqualTo("7쪽");
        assertThat(materials.detail(CORP,9001,null).evidenceLinks()).hasSize(1);
        assertThat(materials.detail(CORP,9011,null).evidenceLinks()).isEmpty();
    }

    @Test void legacyMetadataHttpReadsOneOwnUploadWithoutOpeningMissingSourceOrInferringSite() throws Exception {
        sourceUpload(77);
        assertThat(legacyDocuments.upload(CORP,77).fileName()).isEqualTo("문서.pdf");
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_material",Integer.class)).isZero();
        var token=SecurityContextHolder.getContext().getAuthentication();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/renewal/legacy/uploads/77")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(token)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.id").value(77));
        authenticate(new Actor(1001,"CORP",200L,"PRO",null,null,false));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/renewal/legacy/uploads/77")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(SecurityContextHolder.getContext().getAuthentication())))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        authenticate(new Actor(1002,"CONSULTANT",null,null,null,null,false));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/renewal/legacy/uploads/77")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(SecurityContextHolder.getContext().getAuthentication())))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
    }

    @Test void inactiveAndAutomaticRowsAreNotCurrentManualDocumentLinks() {
        sourceUpload(77);sourceMaterial(9001,1);sourceRevision(9001,9002,1,9003,77);
        nativeInput.saveEvidence(CORP.toNative(),9102,new kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand("기존 근거",null,null,77L),100L,null);
        assertThat(materials.detail(CORP,9001,null).evidenceLinks()).hasSize(1);
        db.update("UPDATE indicator SET active=false WHERE id=9102");
        assertThat(materials.detail(CORP,9001,null).evidenceLinks()).isEmpty();
        db.update("UPDATE indicator SET active=true WHERE id=9102");
        db.update("UPDATE evidence SET origin_key='assessment' WHERE indicator_id=9102");
        assertThat(materials.detail(CORP,9001,null).evidenceLinks()).isEmpty();
    }

    @Test void hiddenExplicitDocumentNeverFallsBackToAnotherDocumentSharingTheUpload() {
        sourceUpload(77);sourceMaterial(9001,1);sourceRevision(9001,9002,1,9003,77);
        sourceMaterial(9011,2);sourceRevision(9011,9012,1,9013,77);
        input.saveCorpInput(CORP,9102,new CorpInputRequest("정확한 원문",null,false,null,null,9003L,"12쪽"),100L,null);
        assertThat(commonSource().materialId()).isEqualTo(9001);

        materials.archive(CORP,9001);
        assertThat(commonSource().materialId()).isNull();
        assertThat(commonSource().pageRef()).isNull();
        assertThat(materials.detail(CORP,9011,null).evidenceLinks()).isEmpty();

        db.update("UPDATE rnw_material SET archived_at=NULL WHERE id=9001");
        assertThat(commonSource().materialId()).isEqualTo(9001);
        db.update("UPDATE site SET deleted_at=now() WHERE id=1");
        assertThat(materialRepository.evidenceUses(9011)).isEqualTo(1);
        assertThat(materials.detail(CORP,9011,null).evidenceLinks()).isEmpty();
        // 현재 범위의 원문이 접근 불가하면 기존 보고서 API도 거절한다. 첨부와 명시 출처는 보존한다.
        assertThatThrownBy(() -> coverage.indicators(CORP,100,"TNFD",null))
                .isInstanceOfSatisfying(kr.terre.global.exception.CustomException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(kr.terre.global.exception.ErrorCode.REPORT_PRIVATE_EVIDENCE));
        assertThat(db.queryForObject("SELECT material_file_id FROM rnw_evidence_source WHERE indicator_id=9102",Long.class)).isEqualTo(9003);
    }

    @Test void nativeDocumentEvidenceMayReferenceAnotherSiteWithoutGuessingBetweenSharedDocuments() {
        sourceUpload(77);sourceMaterial(9001,1);sourceRevision(9001,9002,1,9003,77);
        nativeInput.saveEvidence(CORP.toNative(),9101,new kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand(null,java.math.BigDecimal.ONE,"ha",77L),100L,2L);
        var evidence=coverage.indicators(CORP,100,"TNFD",2L).stream().filter(i->i.indicatorId()==9101).findFirst().orElseThrow().evidence().get(0);
        assertThat(evidence.siteId()).isEqualTo(2);
        assertThat(evidence.materialId()).isEqualTo(9001);
        assertThat(evidence.materialFileId()).isEqualTo(9003);
        assertThat(materials.detail(CORP,9001,null).evidenceLinks()).containsExactly(new kr.terre.renewal.material.MaterialViews.EvidenceLink(
                9101,"TEST-SITE","사업장 숫자","TNFD",2L,"제외 사업장",9003,null));

        sourceMaterial(9011,2);sourceRevision(9011,9012,1,9013,77);
        var ambiguous=coverage.indicators(CORP,100,"TNFD",2L).stream().filter(i->i.indicatorId()==9101).findFirst().orElseThrow().evidence().get(0);
        assertThat(ambiguous.materialId()).isNull();
        assertThat(ambiguous.uploadId()).isEqualTo(77);
        assertThat(materials.detail(CORP,9001,null).evidenceLinks()).isEmpty();
        assertThat(materials.detail(CORP,9011,null).evidenceLinks()).isEmpty();
    }
}
