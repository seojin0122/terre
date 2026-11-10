package kr.terre.renewal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.UUID;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.TokenStore;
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

/** 운영 DB를 받지 않으며 팀 전체 마이그레이션+새 테이블을 독립 스키마에서 검증한다. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class RenewalCoreIntegrationTest {
    static final String SCHEMA="renewal_core_"+UUID.randomUUID().toString().replace("-","");
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @MockitoBean TokenStore tokens;
    @DynamicPropertySource static void isolate(DynamicPropertyRegistry p) {
        String url=System.getenv("SPRING_DATASOURCE_URL");
        if(url==null||!url.matches("jdbc:postgresql://[^/]+/terre_(?:renewal|tiles)_test(?:\\?.*)?"))
            throw new IllegalStateException("terre_renewal_test 또는 terre_tiles_test 전용 DB만 허용합니다");
        p.add("spring.datasource.url",()->url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA+",public");
        p.add("spring.datasource.username",()->System.getenv("SPRING_DATASOURCE_USERNAME"));
        p.add("spring.datasource.password",()->System.getenv("SPRING_DATASOURCE_PASSWORD"));
        p.add("spring.flyway.schemas",()->SCHEMA);p.add("spring.flyway.default-schema",()->SCHEMA);
        p.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
        p.add("terre.company-dir",()->"build/renewal-empty-company");
        p.add("terre.company-mapping-file",()->"");p.add("terre.admin-password",()->"");
        p.add("DOC_ANALYSIS_ENABLED",()->false);
    }
    @BeforeEach void seed(){
        assertThat(db.queryForObject("SELECT current_schema()",String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member,admin_region CASCADE");
        db.execute("INSERT INTO organization(id,name,plan,contract_status) VALUES (101,'합성 고객 A','FREE','ACTIVE'),(102,'합성 고객 B','FREE','ACTIVE')");
        db.execute("INSERT INTO member(id,org_id,email,password_hash,name,role,status,user_type,onboarded_at) VALUES (11,101,'a@example.invalid','unused','담당자 A','CORP','ACTIVE','ESG',now()),(12,102,'b@example.invalid','unused','담당자 B','CORP','ACTIVE','ENV',now()),(13,null,'c@example.invalid','unused','컨설턴트','CONSULTANT','ACTIVE',null,now()),(14,null,'admin@example.invalid','unused','관리자','ADMIN','ACTIVE',null,now())");
        db.execute("INSERT INTO site(id,org_id,name,geom,area_ha,scale_text) VALUES (201,101,'합성 사업장 A',ST_SetSRID(ST_MakePoint(126.85,35.15),4326),12.5,'연산 120만 톤'),(202,102,'합성 사업장 B',ST_SetSRID(ST_MakePoint(126.86,35.16),4326),7,'0 ㎡')");
    }
    MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b,long id,MemberRole role,Long org) {
        Jwt jwt=Jwt.withTokenValue("integration-only").header("alg","none").subject(String.valueOf(id)).build();
        return b.with(authentication(new ActorAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_"+role.name())),new Actor(id,role,org))));
    }
    @Test void 기존_회원과_사업장_읽기_및_기업격리() throws Exception {
        mvc.perform(as(get("/api/v1/renewal/me"),11,MemberRole.CORP,101L)).andExpect(status().isOk()).andExpect(jsonPath("$.org.id").value(101)).andExpect(jsonPath("$.userType").value("ESG 담당"));
        mvc.perform(as(get("/api/v1/renewal/sites"),11,MemberRole.CORP,101L)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].scaleText").value("연산 120만 톤"));
        mvc.perform(as(get("/api/v1/renewal/sites/202"),11,MemberRole.CORP,101L)).andExpect(status().is4xxClientError());
        mvc.perform(as(get("/api/v1/renewal/sites"),13,MemberRole.CONSULTANT,null)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        assertThat(db.queryForObject("SELECT scale_text FROM site WHERE id=201",String.class)).isEqualTo("연산 120만 톤");
        assertThat(db.queryForObject("SELECT count(*) FROM member",Integer.class)).isEqualTo(4);
    }
    @Test void 관리자_권한과_기준자료_읽기() throws Exception {
        mvc.perform(as(get("/api/v1/renewal/admin/users"),11,MemberRole.CORP,101L)).andExpect(status().isForbidden());
        for(String path:List.of("users","orgs","layers","reference-status","frameworks","tables","isic5-mappings/versions","uploads"))
            mvc.perform(as(get("/api/v1/renewal/admin/"+path),14,MemberRole.ADMIN,null)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/renewal/meta")).andExpect(status().isOk()).andExpect(jsonPath("$.sources").isArray());
    }
    @Test void 숫자규모_저장_재조회_빈값과0_다른입력_보존() throws Exception {
        String body="{\"name\":\"합성 사업장 A\",\"lat\":35.15,\"lng\":126.85,\"areaHa\":12.5,\"scaleM2\":0,\"processText\":\"공정 보존\",\"materialText\":\"원료 보존\"}";
        mvc.perform(as(put("/api/v1/renewal/sites/201").contentType(MediaType.APPLICATION_JSON).content(body),11,MemberRole.CORP,101L)).andExpect(status().isOk()).andExpect(jsonPath("$.scaleM2").value(0));
        mvc.perform(as(get("/api/v1/renewal/sites/201"),11,MemberRole.CORP,101L)).andExpect(status().isOk()).andExpect(jsonPath("$.scaleM2").value(0)).andExpect(jsonPath("$.areaHa").value(12.5)).andExpect(jsonPath("$.processText").value("공정 보존"));
        Long rev=db.queryForObject("SELECT input_revision FROM site WHERE id=201",Long.class);
        mvc.perform(as(put("/api/v1/renewal/sites/201").contentType(MediaType.APPLICATION_JSON).content(body),11,MemberRole.CORP,101L)).andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT input_revision FROM site WHERE id=201",Long.class)).isEqualTo(rev);
        mvc.perform(as(put("/api/v1/renewal/sites/201").contentType(MediaType.APPLICATION_JSON).content(body.replace("\"scaleM2\":0","\"scaleM2\":null,\"scaleText\":null")),11,MemberRole.CORP,101L)).andExpect(status().isOk()).andExpect(jsonPath("$.scaleM2").isEmpty());
        assertThat(db.queryForObject("SELECT scale_text FROM site WHERE id=201",String.class)).isNull();
        assertThat(db.queryForObject("SELECT material_text FROM site WHERE id=201",String.class)).isEqualTo("원료 보존");
    }
    @Test void 숨긴자료가_있는_사업장도_원본을_보존한다() throws Exception {
        db.update("INSERT INTO rnw_material(org_id,site_id,kind,created_by,archived_at) VALUES(101,201,'IBAT',11,now())");
        mvc.perform(as(delete("/api/v1/renewal/sites/201"),11,MemberRole.CORP,101L)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SITE_HAS_MATERIALS"));
        assertThat(db.queryForObject("SELECT deleted_at IS NULL FROM site WHERE id=201",Boolean.class)).isTrue();
        assertThat(db.queryForObject("SELECT count(*) FROM rnw_material WHERE site_id=201",Integer.class)).isEqualTo(1);
    }
    @Test void 새_서비스가_기존_엔드포인트를_대체삭제하지_않는다() throws Exception {
        mvc.perform(as(get("/api/v1/sites"),11,MemberRole.CORP,101L)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/renewal/sites/202"),12,MemberRole.CORP,102L)).andExpect(status().isOk()).andExpect(jsonPath("$.scaleM2").value(0)).andExpect(jsonPath("$.areaHa").value(7));
        mvc.perform(get("/api/v1/renewal/internal/ocr/jobs/claim")).andExpect(status().is4xxClientError());
    }
}
