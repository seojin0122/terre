package kr.terre.domain.assessment.infrastructure.repository;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.terre.domain.assessment.model.HexCell;
import kr.terre.domain.assessment.model.HexMapRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** 회사 자료 대신 전용 DB의 UUID 스키마와 합성 도형으로 실제 HTTP·SQL·개인정보 경계를 검증한다. */
@Tag("integration")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class JdbcHexMapRepositoryIntegrationTest {
    private static final String SCHEMA="hex_it_"+UUID.randomUUID().toString().replace("-","");
    private static final Path EMPTY=emptyDirectory();
    @Autowired JdbcTemplate jdbc;
    @Autowired HexMapRepository repository;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @DynamicPropertySource
    static void isolated(DynamicPropertyRegistry registry) {
        String url=System.getenv("SPRING_DATASOURCE_URL");
        if(!HexIntegrationDatabase.accepts(url))
            throw new IllegalStateException("로컬 또는 CI의 전용 PostGIS 테스트 DB를 지정해 주세요");
        registry.add("spring.datasource.url",()->url+(url.contains("?")?"&":"?")+"currentSchema="+SCHEMA+",public");
        registry.add("spring.datasource.username",()->System.getenv("SPRING_DATASOURCE_USERNAME"));
        registry.add("spring.datasource.password",()->System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD",""));
        registry.add("spring.flyway.schemas",()->SCHEMA);
        registry.add("spring.flyway.default-schema",()->SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
        registry.add("terre.company-dir",EMPTY::toString);
        registry.add("terre.company-mapping-file",()->"");
        registry.add("terre.admin-password",()->"");
    }
    @AfterAll void cleanup() throws Exception {
        jdbc.execute("DROP SCHEMA "+SCHEMA+" CASCADE");
        Files.deleteIfExists(EMPTY);
    }

    @Test void HTTP_기본계약_인증_기업격리_직원조회_입력검증() throws Exception {
        long id=site(1,960001,1890001);
        mvc.perform(get("/api/v1/sites/"+id+"/hex")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/sites/"+id+"/hex").with(authentication(token(MemberRole.CORP,2L))))
                .andExpect(status().isNotFound());
        for(MemberRole role:List.of(MemberRole.CORP,MemberRole.CONSULTANT,MemberRole.ADMIN)) {
            mvc.perform(get("/api/v1/sites/"+id+"/hex").with(authentication(token(role,role==MemberRole.CORP?1L:null))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.siteId").value(id))
                    .andExpect(jsonPath("$.assessmentId").isEmpty()).andExpect(jsonPath("$.resolution").value(9))
                    .andExpect(jsonPath("$.speciesGridKm").value(6)).andExpect(jsonPath("$.bandsKm[2]").value(5))
                    .andExpect(jsonPath("$.pressures").isEmpty());
        }
        var c=cell("h3-a",960001,1890001);
        String endpoint="/api/v1/sites/"+id+"/hex";
        mvc.perform(post(endpoint).with(authentication(token(MemberRole.CORP,1L))).contentType(MediaType.APPLICATION_JSON)
                        .content(body(List.of(c))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cells[0].distance").value("NO_DATA"))
                .andExpect(jsonPath("$.cells[0].nearM").isEmpty()).andExpect(jsonPath("$.speciesAreas").isEmpty());
        for(String invalid:List.of("{}","{\"cells\":null}","{\"cells\":[]}","{\"cells\":[null]}",body(List.of(c,c)),
                body(java.util.Collections.nCopies(3001,c)),"{\"cells\":[{\"id\":\"x\",\"ring\":[[127,37],[127.01,37.01],[127.01,37],[127,37.01]]}]}")) {
            mvc.perform(post(endpoint).with(authentication(token(MemberRole.CORP,1L))).contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        mvc.perform(post(endpoint).with(authentication(token(MemberRole.CORP,2L))).contentType(MediaType.APPLICATION_JSON).content(body(List.of(c))))
                .andExpect(status().isNotFound());
    }

    @Test void 비공개와_비민감은_제외하고_1m거리와_원본기하를_보존한다() throws Exception {
        long id=site(1,960001,1890001);
        var c=cell("a",960001,1890001);
        area("PRIVATE",false,true,959990,1889990,960010,1890010);
        area("PUBLIC_NONSENSITIVE",true,false,959990,1889990,960010,1890010);
        assertThat(repository.layers().protectedLayer()).isFalse();
        area("PUBLIC_SENSITIVE",true,true,960002,1889990,960010,1890010);
        String before=hash();
        var geo=repository.cells(List.of(c),5000).get("a");
        assertThat(geo.nearestM()).isCloseTo(1d,within(0.001));
        mvc.perform(post("/api/v1/sites/"+id+"/hex").with(authentication(token(MemberRole.CORP,1L)))
                        .contentType(MediaType.APPLICATION_JSON).content(body(List.of(c))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cells[0].distance").value("WITHIN"))
                .andExpect(jsonPath("$.cells[0].band").value(1)).andExpect(jsonPath("$.cells[0].nearM").value(10));
        assertThat(hash()).isEqualTo(before);
        // 같은 도형을 내부로 옮겼을 때만 실제 거리 0으로 바뀐다.
        jdbc.update("UPDATE protected_area SET geom=ST_Multi(ST_Transform(ST_MakeEnvelope(959990,1889990,960010,1890010,5179),4326)) WHERE kind='PUBLIC_SENSITIVE'");
        assertThat(repository.cells(List.of(c),5000).get("a").nearestM()).isEqualTo(0d);
        jdbc.update("UPDATE protected_kind SET is_public=false WHERE code='PUBLIC_SENSITIVE'");
        assertThat(repository.layers().protectedLayer()).isFalse();
        // 조회는 사업장 입력 버전이나 진단을 만들지 않는다.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assessment",Integer.class)).isZero();
        assertThat(before).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT input_revision FROM site WHERE id=?",Long.class,id)).isEqualTo(0L);
    }

    @Test void 고정6km격자는_서버가_정하고_경계양옆_작은칸으로도_관측점을_노출하지_않는다() throws Exception {
        long id=site(1,960001,1890001);
        jdbc.update("INSERT INTO admin_region(code,name,full_name,level,geom,source) VALUES ('TEST','가상','가상','EMD',ST_Multi(ST_MakeEnvelope(126,36,128,38,4326)),'합성')");
        // 다른 기업 프로젝트의 기록도 원본처럼 전역 고정 격자 집계에만 포함한다.
        jdbc.update("INSERT INTO organization(id,name,plan,contract_status) VALUES(2,'다른 합성 기업','PRO','NONE')");
        long project=jdbc.queryForObject("INSERT INTO customer_project(org_id,region_code,start_month) VALUES(2,'TEST','2026-10') RETURNING id",Long.class);
        jdbc.update("INSERT INTO species(ktsn,korean_name,endangered_grade,source) VALUES('ENDANGERED','비공개 합성 종','I','합성'),('ORDINARY','일반 종',null,'합성')");
        observation(project,1,"ENDANGERED",960010,1890010);
        observation(project,2,"ORDINARY",959990,1890010);
        var left=cell("left",959999,1890001);var right=cell("right",960001,1890001);
        var geos=repository.cells(List.of(left,right),5000);
        var squares=geos.values().stream().map(g->HexMapRepository.Square.of(g.x(),g.y(),6000)).collect(java.util.stream.Collectors.toSet());
        var areas=repository.speciesSquares(squares,6000);
        assertThat(areas).hasSize(1);
        assertThat(areas.keySet()).containsExactly(new HexMapRepository.Square(160,315));
        var ring=areas.values().iterator().next();
        assertThat(ring).hasSizeGreaterThan(4);
        String response=mvc.perform(post("/api/v1/sites/"+id+"/hex").with(authentication(token(MemberRole.CORP,1L)))
                        .contentType(MediaType.APPLICATION_JSON).content(body(List.of(left,right))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cells[0].species").value(false))
                .andExpect(jsonPath("$.cells[1].species").value(true)).andExpect(jsonPath("$.speciesLayer").value(true))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("ktsn","ENDANGERED","비공개 합성 종","count","observed_on");
        // 기록을 같은 격자 안에서 옮기거나 늘려도 공개 결과는 변하지 않는다.
        observation(project,3,"ENDANGERED",965990,1895990);
        assertThat(repository.speciesSquares(squares,6000)).isEqualTo(areas);
    }

    @Test void 최근진단_입력버전과_스냅샷_보존_오래된진단을_구분한다() throws Exception {
        long id=site(1,960001,1890001);
        long revision=jdbc.queryForObject("SELECT input_revision FROM site WHERE id=?",Long.class,id);
        long assessment=jdbc.queryForObject("""
                INSERT INTO assessment(site_id,table_versions,radius_m,summary,input,spatial,site_input_revision,result_snapshot)
                VALUES(?,'{}','{1000,3000,5000}','{}','{}','{}',?,
                '{"pressures":[{"code":"FROZEN","name":"진단 당시 이름","level":"H","levelLabel":"당시 수준","score":4}]}') RETURNING id
                """,Long.class,id,revision);
        assertThat(repository.context(id).assessmentId()).isEqualTo(assessment);
        assertThat(repository.context(id).pressures().get(0).name()).isEqualTo("진단 당시 이름");
        mvc.perform(get("/api/v1/sites/"+id+"/hex").with(authentication(token(MemberRole.CORP,1L))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assessmentId").value(assessment))
                .andExpect(jsonPath("$.pressures[0].name").value("진단 당시 이름"))
                .andExpect(jsonPath("$.pressures[0].byLocation.ND.noLocation").value(true));
        jdbc.update("UPDATE pressure_level SET label='현재 명칭' WHERE code='H'");
        assertThat(repository.context(id).pressures().get(0).levelLabel()).isEqualTo("당시 수준");
        jdbc.update("UPDATE site SET process_text='입력 변경' WHERE id=?",id);
        assertThat(repository.context(id).assessmentId()).isNull();
        jdbc.update("UPDATE site SET process_text=null WHERE id=?",id);
        assertThat(repository.context(id).assessmentId()).isNull();
        mvc.perform(get("/api/v1/sites/"+id+"/hex").with(authentication(token(MemberRole.CORP,1L))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assessmentId").isEmpty())
                .andExpect(jsonPath("$.pressures").isEmpty());
        jdbc.update("UPDATE assessment SET site_input_revision=null WHERE id=?",assessment);
        assertThat(repository.context(id).assessmentId()).isNull();
        assertThat(jdbc.queryForObject("SELECT result_snapshot->'pressures'->0->>'name' FROM assessment WHERE id=?",String.class,assessment)).isEqualTo("진단 당시 이름");
    }

    @Test void 스냅샷없는_기존진단은_저장압력을_조회하고_새로운진단이면_최신것만_연결한다() {
        long id=site(1,960001,1890001);
        jdbc.update("INSERT INTO pressure_type(code,name) VALUES('LIVE','기존 압력')");
        long first=jdbc.queryForObject("""
                INSERT INTO assessment(site_id,table_versions,radius_m,summary,input,spatial,site_input_revision)
                SELECT id,'{}','{1000,3000,5000}','{}','{}','{}',input_revision FROM site WHERE id=? RETURNING id
                """,Long.class,id);
        jdbc.update("INSERT INTO pressure_result(assessment_id,pressure_code,level,score) VALUES(?,'LIVE','H',0.5)",first);
        assertThat(repository.context(id).pressures().get(0).code()).isEqualTo("LIVE");
        assertThat(repository.context(id).assessmentId()).isEqualTo(first);
        // 기존 압력 점수의 PostgreSQL 정수 변환도 원본 경로와 동일하다.
        assertThat(repository.context(id).pressures().get(0).score()).isEqualTo(1);
        jdbc.update("UPDATE site SET process_text='새 입력' WHERE id=?",id);
        long second=jdbc.queryForObject("""
                INSERT INTO assessment(site_id,table_versions,radius_m,summary,input,spatial,site_input_revision)
                SELECT id,'{}','{1000,3000,5000}','{}','{}','{}',input_revision FROM site WHERE id=? RETURNING id
                """,Long.class,id);
        assertThat(repository.context(id).assessmentId()).isEqualTo(second);
        assertThat(repository.context(id).pressures()).isEmpty();
        jdbc.update("UPDATE assessment SET site_input_revision=null WHERE id=?",second);
        assertThat(repository.context(id).assessmentId()).isNull();
    }

    @Test void 운영설정은_다시_심어도_덮어쓰지_않는다() throws Exception {
        jdbc.update("UPDATE app_setting SET value='7' WHERE key='hex.resolution'");
        String migration=new String(new org.springframework.core.io.ClassPathResource("db/migration/V19__seed_hex_map_settings.sql")
                .getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        jdbc.execute(migration);
        assertThat(repository.settings().get("hex.resolution")).isEqualTo("7");
        assertThat(repository.settings().get("hex.species_grid_km")).isEqualTo("6");
    }

    private long site(long org,double x,double y) {
        jdbc.update("INSERT INTO organization(id,name,plan,contract_status) VALUES(?,'합성 기업','FREE','NONE') ON CONFLICT DO NOTHING",org);
        return jdbc.queryForObject("INSERT INTO site(org_id,name,geom) VALUES(?,'합성 사업장',ST_Transform(ST_SetSRID(ST_MakePoint(?,?),5179),4326)) RETURNING id",Long.class,org,x,y);
    }
    private HexCell cell(String id,double x,double y) {
        List<List<Double>> ring=jdbc.query("""
                SELECT ST_X(p) AS x,ST_Y(p) AS y FROM (SELECT ST_Transform(ST_SetSRID(ST_MakePoint(?+dx,?+dy),5179),4326) p
                FROM (VALUES(-0.1,-0.1),(0.1,-0.1),(0.1,0.1),(-0.1,0.1)) o(dx,dy)) v
                """,(rs,n)->List.of(rs.getDouble("x"),rs.getDouble("y")),x,y);
        return HexCell.from(id,ring);
    }
    private void area(String kind,boolean isPublic,boolean sensitive,double x1,double y1,double x2,double y2) {
        jdbc.update("INSERT INTO protected_kind(code,name,is_public,sensitive_area) VALUES(?,?,?,?)",kind,kind,isPublic,sensitive);
        jdbc.update("INSERT INTO protected_area(kind,name,source,geom) VALUES(?,?,'합성',ST_Multi(ST_Transform(ST_MakeEnvelope(?,?,?,?,5179),4326)))",kind,kind,x1,y1,x2,y2);
    }
    private void observation(long project,int row,String ktsn,double x,double y) {
        jdbc.update("INSERT INTO species_observation(project_id,upload_no,row_no,species_name,ktsn,observed_on,observed_precision,geom) VALUES(?,1,?,'합성',?,DATE '2026-10-30','DAY',ST_Transform(ST_SetSRID(ST_MakePoint(?,?),5179),4326))",project,row,ktsn,x,y);
    }
    private String hash() {return jdbc.queryForObject("SELECT md5(string_agg(md5(ST_AsEWKB(geom)::text),'|' ORDER BY id)) FROM protected_area",String.class);}
    private String body(List<HexCell> cells) {return json.writeValueAsString(Map.of("cells",cells.stream().map(c->Map.of("id",c.id(),"ring",c.ring())).toList()));}
    private ActorAuthenticationToken token(MemberRole role,Long org) {
        var actor=new Actor(1,role,org);
        var jwt=Jwt.withTokenValue("synthetic-hex-test").header("alg","none").claim("sub","1").build();
        return new ActorAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_"+role.name())),actor);
    }
    private static Path emptyDirectory() {
        try{return Files.createTempDirectory("terre-hex-empty-");}catch(Exception ex){throw new IllegalStateException(ex);}
    }
}
