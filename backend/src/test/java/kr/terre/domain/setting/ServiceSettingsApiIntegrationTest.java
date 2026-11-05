package kr.terre.domain.setting;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.*;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class ServiceSettingsApiIntegrationTest {
    private static final String SCHEMA="settings97_it_"+UUID.randomUUID().toString().replace("-","");
    private static final Path COMPANY=emptyDirectory();
    private static final String REGION="1101000100", EXTRA="source.aaaaaaaaaaaaaaaaaaaa", PRIVATE="source.bbbbbbbbbbbbbbbbbbbb";
    private static final List<String> BASE=List.of("ktsn","koreanName","scientificName","taxonGroup");
    private static final Actor CORP=new Actor(100,MemberRole.CORP,100L), PRO=new Actor(200,MemberRole.CORP,200L),
            CONSULTANT=new Actor(300,MemberRole.CONSULTANT,null), ADMIN=new Actor(400,MemberRole.ADMIN,null);
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired IssueAccessService access;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean TokenStore tokenStore;

    @DynamicPropertySource static void isolated(DynamicPropertyRegistry r) {
        String url=System.getenv("SPRING_DATASOURCE_URL");
        if (url==null || !url.matches("jdbc:postgresql://[^/]+/terre_tiles_test(?:\\?.*)?"))
            throw new IllegalStateException("terre_tiles_test 전용 DB만 사용합니다");
        r.add("spring.datasource.url",()->url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA+",public");
        r.add("spring.datasource.username",()->System.getenv("SPRING_DATASOURCE_USERNAME"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD",""));
        r.add("spring.flyway.schemas",()->SCHEMA); r.add("spring.flyway.default-schema",()->SCHEMA);
        r.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
        r.add("terre.company-dir",COMPANY::toString); r.add("terre.admin-password",()->"");
    }
    @BeforeEach void fixtures() {
        assertThat(db.queryForObject("select current_schema()",String.class)).isEqualTo(SCHEMA);
        db.execute("truncate organization,member,admin_region,species,species_source_column,app_setting cascade");
        db.update("insert into organization(id,name,plan) values(100,'가상 무료기업','FREE'),(200,'가상 유료기업','PRO')");
        db.update("""
                insert into member(id,org_id,email,password_hash,name,role,status) values
                (100,100,'corp97@example.test','unused','가상 담당자','CORP','ACTIVE'),
                (200,200,'pro97@example.test','unused','가상 담당자','CORP','ACTIVE'),
                (300,null,'consultant97@example.test','unused','가상 담당자','CONSULTANT','ACTIVE'),
                (400,null,'admin97@example.test','unused','가상 관리자','ADMIN','ACTIVE')
                """);
        db.update("""
                insert into admin_region(code,name,full_name,level,geom,source) values(?,'가상동','가상동','EMD',
                ST_Multi(ST_GeomFromText('POLYGON((127 37,127.1 37,127.1 37.1,127 37.1,127 37))',4326)),'가상 경계')
                """,REGION);
        db.update("insert into customer_project(id,org_id,region_code,start_month,created_by) values(100,100,?,'2026-01',300),(200,200,?,'2026-01',300)",REGION,REGION);
        db.update("""
                insert into species(ktsn,korean_name,scientific_name,taxon_group,endangered_grade,source,photo_url,photo_credit,photo_page,source_fields)
                values('101','가상종','Testus alpha','조류','I','가상 출처','https://images.example.test/a.jpg','작가 · CC BY 4.0 · 제공처',
                  'https://example.test/a',?::jsonb)
                """,json.writeValueAsString(Map.of("headers",List.of(List.of("명명자","위도")),"fieldKeys",List.of(EXTRA,PRIVATE),
                "values",List.of("가상 작가","비공개 관측 위치"),"fileName","fiction.xlsx","sourceRow",3,
                "keyVersion",2,"displayAllowedKeys",List.of(EXTRA))));
        db.update("""
                insert into species_source_column(field_key,column_index,original_headers,label,display_allowed,active)
                values(?,0,'[null,"명명자"]','명명자',true,true),(?,1,'[null,"위도"]','위도',false,true),
                ('source.cccccccccccccccccccc',2,'[null,"이전 열"]','이전 열',true,false)
                """,EXTRA,PRIVATE);
        db.update("""
                insert into species_observation(project_id,upload_no,row_no,species_name,ktsn,grade,observed_on,observed_precision,geom)
                values(100,1,1,'가상종','101','I','2024-01-01','DAY',ST_SetSRID(ST_MakePoint(127.01,37.01),4326)),
                (200,1,1,'가상종','101','I','2024-01-01','DAY',ST_SetSRID(ST_MakePoint(127.01,37.01),4326))
                """);
    }
    @AfterAll static void cleanupFiles() throws IOException { Files.deleteIfExists(COMPANY); }

    @Test void 설정이없으면_4개_분류정보와_전체무료로_동작한다() throws Exception {
        mvc.perform(auth(get("/api/v1/admin/service-settings"),ADMIN)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.paywallEnabled").value(false))
                .andExpect(jsonPath("$.freeIssueGroups[0]").value("FIRST")).andExpect(jsonPath("$.freeIssueLimit").value(3))
                .andExpect(jsonPath("$.speciesFieldsByRole.CORP.length()").value(4)).andExpect(jsonPath("$.availableSpeciesFields.length()").value(5));
        mvc.perform(cards(CORP)).andExpect(status().isOk()).andExpect(jsonPath("$[0].displayFields.length()").value(4))
                .andExpect(jsonPath("$[0].photoUrl").value("https://images.example.test/a.jpg"));
    }
    @Test void 관리자외_조회와_변경을_거절한다() throws Exception {
        for (Actor actor:List.of(CORP,CONSULTANT)) {
            mvc.perform(auth(get("/api/v1/admin/service-settings"),actor)).andExpect(status().isForbidden());
            mvc.perform(auth(put("/api/v1/admin/service-settings"),actor).contentType(MediaType.APPLICATION_JSON).content(body(true,BASE)))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/v1/admin/service-settings")).andExpect(status().isUnauthorized());
        assertThat(db.queryForObject("select count(*) from app_setting",Long.class)).isZero();
    }
    @Test void 선택한_원본항목만_역할별로_즉시반영하고_숨긴_기본값은_제외한다() throws Exception {
        save(true,List.of("ktsn",EXTRA));
        String response=mvc.perform(cards(CORP)).andExpect(status().isOk()).andExpect(jsonPath("$[0].koreanName").doesNotExist())
                .andExpect(jsonPath("$[0].scientificName").doesNotExist()).andExpect(jsonPath("$[0].taxonGroup").doesNotExist())
                .andExpect(jsonPath("$[0].displayFields[1].value").value("가상 작가")).andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("비공개 관측 위치","headers","fileName","sourceRow","source_fields");
        mvc.perform(cards(CONSULTANT)).andExpect(status().isOk()).andExpect(jsonPath("$[0].koreanName").value("가상종"))
                .andExpect(jsonPath("$[0].displayFields.length()").value(4));
        mvc.perform(auth(get("/api/v1/admin/service-settings"),ADMIN)).andExpect(jsonPath("$.speciesFieldsByRole.CORP[1]").value(EXTRA));
    }
    @Test void 무료기업은_설정한_그룹과_건수만_열고_유료와_직원은_원래전체를_열람한다() throws Exception {
        var rows=issues();
        save(true,BASE);
        var selected=access.select(CORP,rows);
        assertThat(selected.context().organizationPlan()).isEqualTo("FREE");
        assertThat(selected.context().limited()).isTrue();
        assertThat(selected.openIssueIds()).containsExactly("first","second","third");
        for(Actor actor:List.of(PRO,CONSULTANT,ADMIN)) {
            assertThat(access.select(actor,rows).context().limited()).isFalse();
            assertThat(access.select(actor,rows).openIssueIds()).containsExactlyElementsOf(rows.stream().map(IssueAccessService.Issue::id).toList());
        }
        db.update("update organization set plan='PRO' where id=100");
        assertThat(access.select(CORP,rows).context().organizationPlan()).isEqualTo("PRO");
        assertThat(access.select(CORP,rows).openIssueIds()).hasSize(rows.size());
        db.update("update organization set plan='FREE' where id=100");
        save(false,BASE);
        assertThat(access.select(CORP,rows).openIssueIds()).hasSize(rows.size());
        assertThat(rows).containsExactlyElementsOf(issues());
    }
    @Test void 이슈범위와_과거무료flag는_종요약과_사진카드_전체숨김으로_적용하지않는다() throws Exception {
        save(true,BASE);
        db.update("insert into app_setting(key,value) values('species.free_access','false')");
        mvc.perform(cards(CORP)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(auth(get("/api/v1/regions/"+REGION),CORP)).andExpect(status().isOk())
                .andExpect(jsonPath("$.species.status").value("AVAILABLE")).andExpect(jsonPath("$.species.endangeredCount").value(1));
    }
    @Test void ALL은_해당없음을_제외하고_순위로_고르며_0건이면_전부잠근다() throws Exception {
        savePolicy(true,List.of("ALL"),2);
        assertThat(access.select(CORP,issues()).openIssueIds()).containsExactly("first","second");
        savePolicy(true,List.of("CHECK","REFERENCE"),1000);
        assertThat(access.select(CORP,issues()).openIssueIds()).containsExactly("reference");
        savePolicy(true,List.of("ALL"),0);
        assertThat(access.select(CORP,issues()).openIssueIds()).isEmpty();
        assertThat(access.select(PRO,issues()).openIssueIds()).hasSize(6);
    }
    @Test void 손상된_그룹과_건수설정은_무료기업_열람을_닫고_관리자수정으로_복구한다() throws Exception {
        save(true,BASE);
        for(String bad:List.of("-1","1001","1.5","NaN","Infinity","")) {
            db.update("update app_setting set value=? where key='plan.free.issue_limit'",bad);
            assertThat(access.select(CORP,issues()).context().status()).isEqualTo("INVALID");
            assertThat(access.select(CORP,issues()).openIssueIds()).isEmpty();
            assertThat(access.select(PRO,issues()).openIssueIds()).hasSize(6);
        }
        save(true,BASE);
        db.update("update app_setting set value='ALL,FIRST' where key='plan.free.issue_groups'");
        assertThat(access.select(CORP,issues()).openIssueIds()).isEmpty();
        savePolicy(true,List.of("FIRST"),1);
        assertThat(access.select(CORP,issues()).openIssueIds()).containsExactly("first");
    }
    @Test void 잘못된_그룹과_소수_음수_상한초과와_생략한_설정을_저장하지않는다() throws Exception {
        for(List<String> groups:List.of(List.of("ALL","FIRST"),List.of("NOT_RELEVANT"),List.of("FIRST","FIRST"),List.of("unknown")))
            mvc.perform(auth(put("/api/v1/admin/service-settings"),ADMIN).contentType(MediaType.APPLICATION_JSON)
                    .content(policyBody(true,groups,3,BASE))).andExpect(status().isBadRequest());
        for(Object limit:List.of(-1,1001,new BigDecimal("1.5")))
            mvc.perform(auth(put("/api/v1/admin/service-settings"),ADMIN).contentType(MediaType.APPLICATION_JSON)
                    .content(policyBody(true,List.of("FIRST"),limit,BASE))).andExpect(status().isBadRequest());
        mvc.perform(auth(put("/api/v1/admin/service-settings"),ADMIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"paywallEnabled\":true,\"freeIssueGroups\":[\"FIRST\"],\"speciesFieldsByRole\":{}}"))
                .andExpect(status().isBadRequest());
        assertThat(db.queryForObject("select count(*) from app_setting",Long.class)).isZero();
    }
    @Test void 동시갱신에도_무료정책_세값과_기업플랜은_한묶음으로_읽는다() throws Exception {
        savePolicy(true,List.of("FIRST"),0);
        var executor=Executors.newSingleThreadExecutor();
        var started=new CountDownLatch(1);
        try {
            var writer=executor.submit(()->{
                var tx=new TransactionTemplate(transactions);
                started.countDown();
                for(int i=0;i<40;i++) {
                    boolean closed=i%2==0;
                    tx.executeWithoutResult(status->{
                        db.update("update app_setting set value=? where key='plan.paywall_enabled'",closed?"true":"false");
                        db.update("update app_setting set value=? where key='plan.free.issue_groups'",closed?"FIRST":"ALL");
                        db.update("update app_setting set value=? where key='plan.free.issue_limit'",closed?"0":"1000");
                    });
                }
            });
            assertThat(started.await(10,TimeUnit.SECONDS)).isTrue();
            for(int i=0;i<40;i++) {
                var context=access.context(CORP);
                assertThat(context.organizationPlan()).isEqualTo("FREE");
                if(context.paywallEnabled()) {
                    assertThat(context.freeIssueGroups()).containsExactly("FIRST");
                    assertThat(context.freeIssueLimit()).isZero();
                } else {
                    assertThat(context.freeIssueGroups()).containsExactly("ALL");
                    assertThat(context.freeIssueLimit()).isEqualTo(1000);
                }
            }
            writer.get(30,TimeUnit.SECONDS);
        } finally { executor.shutdownNow(); }
    }
    @Test void 비공개_비활성_중복_알수없는_필드와_누락역할을_거절한다() throws Exception {
        for (List<String> fields:List.of(List.of(PRIVATE),List.of("source.cccccccccccccccccccc"),List.of("geom"),List.of("ktsn","ktsn"))) {
            mvc.perform(auth(put("/api/v1/admin/service-settings"),ADMIN).contentType(MediaType.APPLICATION_JSON).content(body(true,fields)))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(auth(put("/api/v1/admin/service-settings"),ADMIN).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("paywallEnabled",true,"freeIssueGroups",List.of("FIRST"),
                        "freeIssueLimit",3,"speciesFieldsByRole",Map.of("CORP",BASE)))))
                .andExpect(status().isBadRequest());
        assertThat(db.queryForObject("select count(*) from app_setting",Long.class)).isZero();
    }
    @Test void 열이_비공개로_바뀌거나_설정이_손상되면_이전원본을_노출하지않는다() throws Exception {
        save(true,List.of(EXTRA));
        db.update("update species_source_column set display_allowed=false where field_key=?",EXTRA);
        mvc.perform(cards(CORP)).andExpect(content().json("[]")).andExpect(header().string("X-Terre-Settings-Status","INVALID"));
        db.update("update app_setting set value='[\"ktsn\",123]' where key='species.display_fields.CORP'");
        mvc.perform(cards(CORP)).andExpect(content().json("[]")).andExpect(header().string("X-Terre-Settings-Status","INVALID"));
        save(true,BASE);
        mvc.perform(cards(CORP)).andExpect(jsonPath("$.length()").value(1));
    }
    @Test void 원본_숫자와_빈값을_문자열과_null로_투영한다() throws Exception {
        save(true,List.of(EXTRA));
        db.update("update species set source_fields=jsonb_set(source_fields,'{values}','[2024,null]'::jsonb) where ktsn='101'");
        mvc.perform(cards(CORP)).andExpect(jsonPath("$[0].displayFields[0].value").value("2024"));
        db.update("update species set source_fields=jsonb_set(source_fields,'{values}','[null,null]'::jsonb) where ktsn='101'");
        mvc.perform(cards(CORP)).andExpect(jsonPath("$[0].displayFields[0].value").isEmpty());
    }
    @Test void 설정저장_중간실패는_기존_설정_전체를_유지한다() throws Exception {
        save(true,BASE);
        var before=db.queryForList("select key,value from app_setting order by key");
        db.execute("CREATE FUNCTION fail97_setting() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.key='species.display_fields.CORP' THEN RAISE EXCEPTION 'synthetic failure'; END IF; RETURN NEW; END $$");
        db.execute("CREATE TRIGGER fail97_setting BEFORE UPDATE ON app_setting FOR EACH ROW EXECUTE FUNCTION fail97_setting()");
        try {
            mvc.perform(auth(put("/api/v1/admin/service-settings"),ADMIN).contentType(MediaType.APPLICATION_JSON).content(body(false,List.of(EXTRA))))
                    .andExpect(status().isServiceUnavailable());
            assertThat(db.queryForList("select key,value from app_setting order by key")).isEqualTo(before);
        } finally { db.execute("DROP TRIGGER fail97_setting ON app_setting"); db.execute("DROP FUNCTION fail97_setting()"); }
    }
    private void save(boolean enabled,List<String> selected) throws Exception {
        mvc.perform(auth(put("/api/v1/admin/service-settings"),ADMIN).contentType(MediaType.APPLICATION_JSON).content(body(enabled,selected)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
    }
    private String body(boolean enabled,List<String> fields) { return policyBody(enabled,List.of("FIRST"),3,fields); }
    private String policyBody(boolean enabled,List<String> groups,Object limit,List<String> fields) {
        return json.writeValueAsString(Map.of("paywallEnabled",enabled,"freeIssueGroups",groups,"freeIssueLimit",limit,
                "speciesFieldsByRole",Map.of("CORP",fields,"CONSULTANT",BASE,"ADMIN",BASE)));
    }
    private void savePolicy(boolean enabled,List<String> groups,int limit) throws Exception {
        mvc.perform(auth(put("/api/v1/admin/service-settings"),ADMIN).contentType(MediaType.APPLICATION_JSON)
                .content(policyBody(enabled,groups,limit,BASE))).andExpect(status().isOk());
    }
    private List<IssueAccessService.Issue> issues() {
        return new ArrayList<>(List.of(new IssueAccessService.Issue("reference",4,"REFERENCE"),
                new IssueAccessService.Issue("not-relevant",2,"NOT_RELEVANT"),new IssueAccessService.Issue("second",3,"FIRST"),
                new IssueAccessService.Issue("fourth",7,"FIRST"),new IssueAccessService.Issue("first",1,"FIRST"),
                new IssueAccessService.Issue("third",6,"FIRST")));
    }
    private MockHttpServletRequestBuilder cards(Actor actor) { return auth(get("/api/v1/regions/species").param("codes",REGION),actor); }
    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request,Actor actor) {
        Jwt jwt=Jwt.withTokenValue("synthetic").header("alg","none").subject(Long.toString(actor.memberId())).build();
        return request.with(authentication(new ActorAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_"+actor.role().name())),actor)));
    }
    private static Path emptyDirectory() {
        try { return Files.createTempDirectory("terre-settings97-company-empty-"); }
        catch (IOException ex) { throw new IllegalStateException(ex); }
    }
}
