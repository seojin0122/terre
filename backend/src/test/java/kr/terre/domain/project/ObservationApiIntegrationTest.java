package kr.terre.domain.project;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.domain.project.application.ObservationService;
import kr.terre.domain.project.model.ObservationRepository;
import kr.terre.domain.species.application.NearbySpeciesService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 전용 PostGIS의 임시 스키마와 합성 CSV만 사용한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class ObservationApiIntegrationTest {
    private static final String SCHEMA = "observation_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Actor STAFF = new Actor(1000, MemberRole.CONSULTANT, null);
    private static final Actor ADMIN = new Actor(1001, MemberRole.ADMIN, null);
    private static final Actor CORP = new Actor(101, MemberRole.CORP, 100L);
    private static final String HEADER = "종명,위도,경도,관측일\n";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObservationService service;
    @Autowired NearbySpeciesService nearby;
    @Autowired ObjectMapper json;
    @MockitoBean TokenStore tokenStore;
    @MockitoSpyBean ObservationRepository observationRepository;

    @DynamicPropertySource static void isolate(DynamicPropertyRegistry properties) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://[^/]+/terre_(observations|tiles)_test(?:\\?.*)?"))
            throw new IllegalStateException("전용 terre_tiles_test 또는 terre_observations_test DB를 지정해 주세요.");
        properties.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        properties.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", ""));
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        properties.add("terre.company-dir", () -> Path.of("build", SCHEMA, "empty-company").toAbsolutePath().toString());
        properties.add("terre.company-mapping-file", () -> "");
        properties.add("terre.admin-password", () -> "");
    }
    @BeforeEach void fixtures() {
        assertThat(db.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        db.execute("DROP TRIGGER IF EXISTS reject_log ON upload_log");
        db.execute("DROP TRIGGER IF EXISTS reject_observation ON species_observation");
        db.execute("TRUNCATE organization,member,admin_region,species CASCADE");
        db.update("INSERT INTO organization(id,name,plan,contract_status) VALUES(100,'합성 기업','FREE','ACTIVE'),(200,'다른 합성 기업','FREE','ACTIVE')");
        db.update("""
                INSERT INTO member(id,org_id,email,password_hash,name,role,status) VALUES
                (1000,NULL,'staff@example.test','unused','합성 직원','CONSULTANT','ACTIVE'),
                (1001,NULL,'admin@example.test','unused','합성 관리자','ADMIN','ACTIVE'),
                (101,100,'corp@example.test','unused','합성 기업 담당자','CORP','ACTIVE')
                """);
        db.update("""
                INSERT INTO admin_region(code,name,full_name,level,parent_code,geom,source)
                VALUES('1101000100','합성동','합성도 합성시 합성동','EMD',NULL,
                ST_Multi(ST_GeomFromText('POLYGON((126 34,128 34,128 36,126 36,126 34))',4326)),'합성')
                """);
        db.update("INSERT INTO customer_project(id,org_id,region_code,start_month,created_by) VALUES(10,100,'1101000100','2024-01',1000),(20,200,'1101000100','2024-01',1001)");
        db.update("""
                INSERT INTO species(ktsn,korean_name,scientific_name,taxon_group,endangered_grade,source) VALUES
                ('T100','합성보호종','Test one','가상','I','합성'),
                ('T101','합성보호종','Test two','가상',NULL,'합성'),
                ('T200','합성일반종','Test common','가상',NULL,'합성'),
                ('T300','합성이급종','Test grade two','가상','II','합성')
                """);
    }
    @AfterAll void cleanup() { db.execute("DROP SCHEMA " + SCHEMA + " CASCADE"); }

    @Test void 업로드_상세_지점_최신월과_이력을_왕복한다() throws Exception {
        String csv = HEADER + "합성보호종,35,127,2024-05-17\n합성일반종,,,2023\n미매칭종,35.01,127,2025-09\n합성이급종,35.02,127,2024-06\n";
        var result = upload(STAFF, 10, "../합성.csv", csv, 201);
        assertThat(result.path("uploadNo").asInt()).isOne();
        assertThat(result.path("rows").asInt()).isEqualTo(4);
        assertThat(result.path("graded").asInt()).isEqualTo(2);
        assertThat(result.path("unmatched").asInt()).isOne();
        assertThat(result.path("withCoordinates").asInt()).isEqualTo(3);
        assertThat(db.queryForObject("SELECT ktsn FROM species_observation WHERE species_name='합성보호종'", String.class)).isEqualTo("T100");
        assertThat(db.queryForObject("SELECT ktsn FROM species_observation WHERE species_name='미매칭종'", String.class)).isNull();
        var detail = getAs(STAFF, "/api/v1/projects/10", 200);
        assertThat(detail.path("project").path("lastRecordMonth").asString()).isEqualTo("2025-09");
        assertThat(detail.path("records").asInt()).isEqualTo(4);
        assertThat(detail.path("recent").get(1).path("observedOn").asString()).isEqualTo("2023");
        assertThat(detail.path("recent").get(2).path("matched").asBoolean()).isFalse();
        var points = getAs(ADMIN, "/api/v1/projects/10/observations/points", 200);
        assertThat(points.path("withCoordinates").asInt()).isEqualTo(3);
        assertThat(points.path("points")).hasSize(3);
        assertThat(points.path("points").get(0).path("grade").asString()).isIn("I", "II");
        assertThat(db.queryForMap("SELECT file_name,saved,rows_saved FROM upload_log")).containsEntry("file_name", "합성.csv").containsEntry("saved", true).containsEntry("rows_saved", 4);
        var second = upload(ADMIN, 10, "two.CSV", HEADER + "합성보호종,,,2024\n", 201);
        assertThat(second.path("uploadNo").asInt()).isEqualTo(2);
    }
    @Test void 잘못된_행은_전체_미저장하고_INVALID_ROWS와_행번호를_돌려준다() throws Exception {
        var result = upload(STAFF, 10, "합성.csv", HEADER + "합성보호종,35,127,2024\n오류,35,,2024\n", 400);
        assertThat(result.path("saved").asBoolean()).isFalse();
        assertThat(result.path("code").asString()).isEqualTo("INVALID_ROWS");
        assertThat(result.path("errors").get(0).path("row").asInt()).isEqualTo(3);
        assertThat(count("species_observation")).isZero();
        assertThat(db.queryForObject("SELECT saved FROM upload_log", Boolean.class)).isFalse();
    }
    @ParameterizedTest @EnumSource(value=MemberRole.class,names={"CORP"})
    void 기업_담당자는_내용과_크기에_관계없이_원본_API_접근이_403이다(MemberRole role) throws Exception {
        for (String csv : List.of("", HEADER + "합성보호종,35,127,2024")) upload(CORP, 10, "a.csv", csv, 403);
        mvc.perform(multipart("/api/v1/projects/10/observations").file(new MockMultipartFile("file", "a.csv", "text/csv", new byte[ObservationService.MAX_BYTES+1]))
                .with(authentication(token(CORP)))).andExpect(status().isForbidden());
        getAs(CORP, "/api/v1/projects/10", 403);
        getAs(CORP, "/api/v1/projects/10/observations/points", 403);
        assertThat(count("species_observation")).isZero();
    }
    @Test void 없는_프로젝트와_미로그인을_거절한다() throws Exception {
        upload(STAFF, 999, "a.csv", HEADER + "합성보호종,,,2024", 404);
        getAs(STAFF, "/api/v1/projects/999", 404);
        getAs(STAFF, "/api/v1/projects/999/observations/points", 404);
        mvc.perform(get("/api/v1/projects/10")).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/v1/projects/10/observations").file(file("a.csv", HEADER))).andExpect(status().isUnauthorized());
    }
    @Test void 파일종류_빈파일_크기와_실제읽기상한을_검사한다() throws Exception {
        upload(STAFF,10,"a.pdf",HEADER,415);
        upload(STAFF,10,"a.csv","",400);
        mvc.perform(multipart("/api/v1/projects/10/observations").file(new MockMultipartFile("file","a.csv","text/csv",new byte[ObservationService.MAX_BYTES+1]))
                .with(authentication(token(STAFF)))).andExpect(status().isBadRequest());
        var understated = new MockMultipartFile("file","a.csv","text/csv",new byte[ObservationService.MAX_BYTES+1]) {
            @Override public long getSize() { return 1; }
        };
        mvc.perform(multipart("/api/v1/projects/10/observations").file(understated).with(authentication(token(STAFF))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        assertThat(count("species_observation")).isZero();
    }
    @Test void 회차는_프로젝트별이며_같은_프로젝트_동시_업로드는_다른_회차다() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try {
            byte[] bytes = (HEADER + "합성보호종,35,127,2024\n").getBytes(StandardCharsets.UTF_8);
            var first = executor.submit(() -> upload(STAFF,10,"one.csv",new String(bytes,StandardCharsets.UTF_8),201).path("uploadNo").asInt());
            var second = executor.submit(() -> upload(ADMIN,10,"two.csv",new String(bytes,StandardCharsets.UTF_8),201).path("uploadNo").asInt());
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(1,2);
            assertThat(upload(ADMIN,20,"other.csv",new String(bytes,StandardCharsets.UTF_8),201).path("uploadNo").asInt()).isOne();
            assertThat(getAs(STAFF,"/api/v1/projects/10",200).path("records").asInt()).isEqualTo(2);
            assertThat(getAs(STAFF,"/api/v1/projects/20",200).path("records").asInt()).isOne();
        } finally { executor.shutdownNow(); }
    }
    @ParameterizedTest @ValueSource(strings={"upload_log","species_observation"})
    void 저장_중간이나_성공이력_실패는_관측과_성공기록을_전체_롤백한다(String table, CapturedOutput output) throws Exception {
        db.execute("CREATE OR REPLACE FUNCTION reject_csv_test() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'synthetic failure' USING DETAIL='합성비밀종 35.123456789 127.987654321'; END $$");
        String trigger = table.equals("upload_log") ? "reject_log" : "reject_observation";
        String condition = table.equals("species_observation") ? " WHEN (NEW.row_no=3)" : "";
        db.execute("CREATE TRIGGER " + trigger + " BEFORE INSERT ON " + table + " FOR EACH ROW" + condition + " EXECUTE FUNCTION reject_csv_test()");
        upload(STAFF,10,"a.csv",HEADER+"합성보호종,35,127,2024\n합성이급종,35,127,2024\n",503);
        assertThat(count("species_observation")).isZero(); assertThat(count("upload_log")).isZero();
        assertThat(output.getAll()).doesNotContain("합성비밀종", "35.123456789", "127.987654321");
    }
    @Test void 계약_종료_자료도_직원은_보존해서_조회하고_추가할_수_있다() throws Exception {
        db.update("UPDATE organization SET contract_status='ENDED' WHERE id=100");
        upload(STAFF,10,"a.csv",HEADER+"합성보호종,,,2024",201);
        assertThat(getAs(ADMIN,"/api/v1/projects/10",200).path("records").asInt()).isOne();
    }
    @Test void 미매칭은_지역과_반경의_사용가능_자료가_아니며_일반종은_실제_영종이다() throws Exception {
        upload(STAFF,10,"a.csv",HEADER+"미매칭,35,127,2024",201);
        assertThat(nearby.summarize(35,127,List.of(5000)).datasetPresent()).isFalse();
        var unavailable = getAs(CORP,"/api/v1/regions/1101000100",200);
        assertThat(unavailable.path("species").path("status").asString()).isEqualTo("NO_RECORDS");
        upload(STAFF,10,"b.csv",HEADER+"합성일반종,35,127,2024-04\n미매칭,35,127,2025-12",201);
        var zero = nearby.summarize(35,127,List.of(5000));
        assertThat(zero.datasetPresent()).isTrue(); assertThat(zero.counts().get(0).total()).isZero();
        var available = getAs(CORP,"/api/v1/regions/1101000100",200);
        assertThat(available.path("species").path("status").asString()).isEqualTo("AVAILABLE");
        assertThat(available.path("species").path("lastObservedYear").asInt()).isEqualTo(2024);
        assertThat(available.toString()).doesNotContain("\"lat\"", "\"lng\"", "\"nearestM\"", "\"observationCount\"");
    }
    @Test void 좌표없는_행은_표에만_남고_매칭된_보호종은_고유종으로_센다() throws Exception {
        upload(STAFF,10,"a.csv",HEADER+"합성보호종,,,2025\n합성보호종,35,127,2024\n합성보호종,35.001,127,2024\n합성이급종,35.01,127,2024",201);
        var summary=nearby.summarize(35,127,List.of(5000));
        assertThat(summary.counts().get(0).total()).isEqualTo(2);
        assertThat(summary.counts().get(0).grade1()).isOne(); assertThat(summary.counts().get(0).grade2()).isOne();
        var region=getAs(CORP,"/api/v1/regions/1101000100",200);
        assertThat(region.path("species").path("endangeredCount").asInt()).isEqualTo(2);
        assertThat(getAs(STAFF,"/api/v1/projects/10/observations/points",200).path("withCoordinates").asInt()).isEqualTo(3);
    }
    @Test void 다른기업_관측은_지역과_반경의_공통집계로_제공하지만_원본은_기업에_공개하지_않는다() throws Exception {
        upload(ADMIN,20,"a.csv",HEADER+"합성보호종,35,127,2024",201);
        var region = getAs(CORP,"/api/v1/regions/1101000100",200);
        assertThat(region.path("species").path("status").asString()).isEqualTo("AVAILABLE");
        assertThat(region.path("species").path("endangeredCount").asInt()).isOne();
        assertThat(region.path("species").toString()).doesNotContain("projectId", "orgId", "nearestM", "observationCount", "35.0", "127.0");
        assertThat(nearby.summarize(35,127,List.of(5000)).counts().get(0).total()).isOne();
        getAs(CORP,"/api/v1/projects/20",403);
        getAs(CORP,"/api/v1/projects/20/observations/points",403);
    }
    @Test void 오만행_경계와_정밀좌표_응답상한을_실제로_저장해_검사한다() throws Exception {
        upload(STAFF,10,"a.csv",HEADER+"합성보호종,35,127,2024\n".repeat(50_000),201);
        assertThat(count("species_observation")).isEqualTo(50_000);
        assertThat(getAs(STAFF,"/api/v1/projects/10",200).path("recent")).hasSize(200);
        var points=getAs(STAFF,"/api/v1/projects/10/observations/points",200);
        assertThat(points.path("withCoordinates").asInt()).isEqualTo(50_000);
        assertThat(points.path("points")).hasSize(20_000);
        upload(STAFF,10,"b.csv",HEADER+"합성보호종,,,2024\n".repeat(50_001),400);
        assertThat(count("species_observation")).isEqualTo(50_000);
    }
    @Test void 상세를_읽는_중_업로드가_완료돼도_프로젝트와_건수와_최근행은_같은_시점이다() throws Exception {
        var countsReached = new CountDownLatch(1);
        var resumeRead = new CountDownLatch(1);
        doAnswer(invocation -> {
            countsReached.countDown();
            if (!resumeRead.await(15, TimeUnit.SECONDS)) throw new AssertionError("상세 읽기 재개 신호가 없습니다.");
            return invocation.callRealMethod();
        }).when(observationRepository).counts(10);
        var executor = Executors.newSingleThreadExecutor();
        try {
            var read = executor.submit(() -> getAs(STAFF,"/api/v1/projects/10",200));
            assertThat(countsReached.await(10, TimeUnit.SECONDS)).isTrue();
            upload(ADMIN,10,"concurrent.csv",HEADER+"합성보호종,35,127,2024\n",201);
            resumeRead.countDown();
            var before = read.get(20, TimeUnit.SECONDS);
            assertThat(before.path("project").path("records").asInt()).isZero();
            assertThat(before.path("records").asInt()).isZero();
            assertThat(before.path("recent")).isEmpty();
            var after = getAs(STAFF,"/api/v1/projects/10",200);
            assertThat(after.path("project").path("records").asInt()).isOne();
            assertThat(after.path("records").asInt()).isOne();
            assertThat(after.path("recent")).hasSize(1);
        } finally { resumeRead.countDown(); executor.shutdownNow(); }
    }
    private long count(String table) { return db.queryForObject("SELECT count(*) FROM " + table,Long.class); }
    private MockMultipartFile file(String name,String text) { return new MockMultipartFile("file",name,"text/csv",text.getBytes(StandardCharsets.UTF_8)); }
    private JsonNode upload(Actor actor,long id,String name,String text,int statusCode) throws Exception {
        return json.readTree(mvc.perform(multipart("/api/v1/projects/{id}/observations",id).file(file(name,text)).with(authentication(token(actor))))
                .andExpect(status().is(statusCode)).andReturn().getResponse().getContentAsByteArray());
    }
    private JsonNode getAs(Actor actor,String path,int statusCode) throws Exception {
        return json.readTree(mvc.perform(get(path).with(authentication(token(actor)))).andExpect(status().is(statusCode)).andReturn().getResponse().getContentAsByteArray());
    }
    private ActorAuthenticationToken token(Actor actor) {
        return new ActorAuthenticationToken(Jwt.withTokenValue("observation-test").header("alg","none").subject(Long.toString(actor.memberId())).build(),
                List.of(new SimpleGrantedAuthority("ROLE_"+actor.role().name())),actor);
    }
}
