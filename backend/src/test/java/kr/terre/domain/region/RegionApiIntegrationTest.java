package kr.terre.domain.region;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 전용 DB의 임시 스키마와 가상 도형으로 인증·공간 집계·공개 범위를 함께 검증한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RegionApiIntegrationTest {
    private static final String SCHEMA = "region_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Path COMPANY_DIR = emptyDirectory();
    private static final String A = "112001", B = "112002", C = "112003", EMPTY = "112004";
    private static final Actor CORP = new Actor(100, MemberRole.CORP, 100L);
    private static final Actor OTHER = new Actor(200, MemberRole.CORP, 200L);
    private static final Actor CONSULTANT = new Actor(300, MemberRole.CONSULTANT, null);
    private static final Actor ADMIN = new Actor(500, MemberRole.ADMIN, null);

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean TokenStore tokenStore;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://[^/]+/terre_(regions|tiles)_test(?:\\?.*)?")) {
            throw new IllegalStateException("terre_regions_test 또는 terre_tiles_test 전용 PostGIS DB를 지정해 주세요");
        }
        registry.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        registry.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", ""));
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        registry.add("terre.company-dir", COMPANY_DIR::toString);
        registry.add("terre.admin-password", () -> "");
    }

    @BeforeEach
    void 가상자료를_준비한다() {
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        jdbc.execute("truncate organization, member, admin_region, protected_area, protected_kind, species, app_setting cascade");
        region("11", "가상도", "SIDO", null, 127, 127.02);
        region("11200", "가상시", "SGG", "11", 127, 127.02);
        region(A, "가상가동", "EMD", "11200", 127, 127.01);
        region(B, "가상나동", "EMD", "11200", 127.01, 127.02);
        region(C, "가상중복동", "EMD", "11200", 127.005, 127.015);
        region(EMPTY, "가상빈동", "EMD", "11200", 128, 128.01);
        jdbc.update("insert into organization(id,name,plan) values (100,'가상 기업 A','FREE'),(200,'가상 기업 B','PRO')");
        jdbc.update("""
                insert into member(id,org_id,email,password_hash,name,role,status) values
                (100,100,'a@example.test','unused','가상 기업 A','CORP','ACTIVE'),
                (200,200,'b@example.test','unused','가상 기업 B','CORP','ACTIVE'),
                (300,null,'c@example.test','unused','가상 담당자 A','CONSULTANT','ACTIVE'),
                (400,null,'d@example.test','unused','가상 담당자 B','CONSULTANT','ACTIVE')
                """);
        jdbc.update("""
                insert into customer_project(id,org_id,region_code,start_month,created_by)
                values (100,100,?,'2026-01',300),(200,200,?,'2026-01',400)
                """, A, A);
        for (int i = 101; i <= 107; i++) {
            species(i, i <= 103 ? "I" : "II");
            observation(100, i, 127.005, 37.005);
        }
        observation(100, 101, 127.006, 37.005);
        species(999, "I");
        observation(200, 999, 127.005, 37.005);
        species(888, "I");
        jdbc.update("""
                insert into species_observation(project_id,upload_no,row_no,species_name,ktsn,observed_on,observed_precision)
                values (100,1,888,'좌표 없는 가상종','888','2026-01-01','YEAR')
                """);
        jdbc.update("""
                insert into species_candidate(region_code,project_id,ktsn,species_name,source_kind,source_label)
                values (?,100,'888','가상 후보','MANUAL','가상 후보 자료')
                """, A);
        species(900, null);
        observation(100, 900, 127.015, 37.005);
        jdbc.update("update species set photo_url=?,photo_credit=?,photo_page=? where ktsn='101'",
                "https://images.example.test/101.jpg", "가상 작가 · CC BY-SA 4.0 · 위키미디어 공용", "https://example.test/photo101");
        jdbc.update("update species set photo_url=?,photo_credit=?,photo_page=? where ktsn='102'",
                "https://images.example.test/102.jpg", "가상 작가 · CC BY-NC 4.0", "https://example.test/photo102");
        jdbc.update("""
                insert into region_elevation(region_code,min_m,max_m,mean_m,cells,source)
                values (?, -10,10,0,10,'가상 DEM'), (?,0,40,20,30,'가상 DEM'), (?,0,10,5,10,'가상 DEM')
                """, A, B, C);
        kind("TEST_PUBLIC", true);
        kind("TEST_PRIVATE", false);
        kind("NATIONAL_PARK_3KM", true);
        area("TEST_PUBLIC", "가상 공개 1", 127, 127.01);
        area("TEST_PUBLIC", "가상 공개 2", 127, 127.01);
        area("TEST_PRIVATE", "가상 비공개", 127, 127.02);
        area("NATIONAL_PARK_3KM", "가상 버퍼", 127, 127.02);
    }

    @AfterAll
    void 임시자료를_정리한다() throws IOException {
        jdbc.execute("drop schema " + SCHEMA + " cascade");
        Files.deleteIfExists(COMPANY_DIR);
    }

    @Test
    void 검색과_계층목록은_프론트_계약과_일치하고_와일드카드를_문자로_처리한다() throws Exception {
        mvc.perform(as(CORP, "/api/v1/regions?q=가상가동"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].code").value(A))
                .andExpect(jsonPath("$[0].level").value("EMD")).andExpect(jsonPath("$[0].bbox.length()").value(4));
        for (String query : List.of("", "%", "_", "!", "없는지역")) {
            mvc.perform(as(CORP, "/api/v1/regions").queryParam("q", query))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        }
        mvc.perform(as(CORP, "/api/v1/regions/list")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("11")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(as(CORP, "/api/v1/regions/list?parent=11")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("11200"));
        mvc.perform(as(CORP, "/api/v1/regions/list?parent=11200")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));
        mvc.perform(as(CORP, "/api/v1/regions/list?parent=" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void 여러_검색어는_순서와_공백에_관계없이_모두_매칭하고_와일드카드를_허용하지_않는다() throws Exception {
        jdbc.update("update admin_region set name='돌산읍',full_name='전라남도 여수시 돌산읍' where code=?", A);
        jdbc.update("update admin_region set name='화양면',full_name='전라남도 여수시 화양면' where code=?", B);
        for (String query : List.of("여수 돌산", "돌산 여수", "  여수   돌산  ", "여수\t돌산", "전라남도 여수 돌산")) {
            mvc.perform(as(CORP, "/api/v1/regions").queryParam("q", query))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].code").value(A));
        }
        for (String query : List.of("여수 없는지역", "여수 %", "여수 _", "여수 !")) {
            mvc.perform(as(CORP, "/api/v1/regions").queryParam("q", query))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        }
    }

    @Test
    void 단일상세와_중복제거한_단일요약은_같고_영_고도를_유지한다() throws Exception {
        String detail = body(CORP, "/api/v1/regions/" + A);
        assertThat(body(CORP, "/api/v1/regions/summary?codes=" + A + "," + A)).isEqualTo(detail);
        assertThat(number(detail, "$.elevation.meanM")).isZero();
        assertThat(number(detail, "$.elevation.minM")).isEqualTo(-10);
        assertThat(JsonPath.<String>read(detail, "$.dataStatus.elevation")).isEqualTo("AVAILABLE");
    }

    @Test
    void 복수_지역은_면적과_종을_중복제거하고_고도는_셀수로_가중한다() throws Exception {
        String merged = body(CORP, "/api/v1/regions/summary?codes=" + B + "," + A + "," + A);
        assertThat(JsonPath.<List<String>>read(merged, "$.codes")).containsExactly(A, B);
        assertThat(number(merged, "$.areaKm2")).isGreaterThan(number(body(CORP, "/api/v1/regions/" + A), "$.areaKm2"));
        assertThat(number(merged, "$.elevation.meanM")).isEqualTo(15);
        assertThat(number(merged, "$.species.endangeredCount")).isEqualTo(8);
        String overlap = body(CORP, "/api/v1/regions/summary?codes=" + A + "," + C);
        assertThat(JsonPath.<Object>read(overlap, "$.elevation")).isNull();
        assertThat(JsonPath.<String>read(overlap, "$.dataStatus.elevation")).isEqualTo("PARTIAL");
    }

    @Test
    void 보호지역은_공개자료만_집계하고_중복과_공원버퍼를_합계에서_제외한다() throws Exception {
        String detail = body(CORP, "/api/v1/regions/" + A);
        assertThat(JsonPath.<List<?>>read(detail, "$.protectedAreas")).hasSize(3);
        assertThat(detail).doesNotContain("TEST_PRIVATE", "가상 비공개");
        assertThat(number(detail, "$.protectedTotal.designations")).isEqualTo(2);
        assertThat(number(detail, "$.protectedTotal.shareOfRegion")).isCloseTo(1, within(0.00001));
        assertThat(number(detail, "$.protectedTotal.overlapKm2")).isCloseTo(number(detail, "$.areaKm2"), within(0.00001));
        String merged = body(CORP, "/api/v1/regions/summary?codes=" + A + "," + B);
        assertThat(number(merged, "$.protectedTotal.shareOfRegion")).isCloseTo(0.5, within(0.0001));
        jdbc.update("update protected_kind set is_public=false");
        mvc.perform(as(CORP, "/api/v1/regions/" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.protectedLayer").value(false)).andExpect(jsonPath("$.protectedTotal").isEmpty())
                .andExpect(jsonPath("$.dataStatus.protectedAreas").value("NO_DATA"));
    }

    @Test
    void 미리_계산을_채운_뒤에도_서로_겹치는_읍면동을_함께_고르면_겹친_곳을_한번만_센다() throws Exception {
        // 준비(Given): 적재기가 적재 끝에 하듯 읍면동별 보호지역 겹침을 미리 계산해 둔다. C 는 A 와 절반이 겹치는 읍면동이다.
        assertThat(jdbc.queryForObject("select refresh_protected_area_display()", Boolean.class)).isTrue();
        double areaA = number(body(CORP, "/api/v1/regions/" + A), "$.areaKm2");

        // 실행(When): 서로 겹치는 A · C 를 함께 고른다.
        String merged = body(CORP, "/api/v1/regions/summary?codes=" + A + "," + C);
        double mergedArea = number(merged, "$.areaKm2");

        // 검증(Then): 공개 보호지역 두 곳은 A 를 덮으므로 A ∪ C 안에서는 A 만큼, 공원 버퍼는 A ∪ C 전체만큼이다.
        //            읍면동 값을 그대로 더해 겹친 곳을 두 번 세지 않는다.
        List<Map<String, Object>> areas = JsonPath.read(merged, "$.protectedAreas");
        assertThat(areas).hasSize(3);
        for (Map<String, Object> area : areas) {
            double expected = "NATIONAL_PARK_3KM".equals(area.get("kind")) ? mergedArea : areaA;
            assertThat(((Number) area.get("overlapKm2")).doubleValue()).as("%s 면적", area.get("name"))
                    .isCloseTo(expected, within(0.00001));
            assertThat(((Number) area.get("shareOfRegion")).doubleValue()).as("%s 비율", area.get("name"))
                    .isCloseTo(expected / mergedArea, within(0.0001));
        }
        // 검증(Then): 합계(버퍼 제외)도 A 만큼이고, 비율은 합친 지역 면적 기준이다.
        assertThat(number(merged, "$.protectedTotal.overlapKm2")).isCloseTo(areaA, within(0.00001));
        assertThat(number(merged, "$.protectedTotal.shareOfRegion")).isCloseTo(areaA / mergedArea, within(0.0001));
    }

    @Test
    void 같은_표시그룹은_한건과_합집합면적이며_지역밖_대표id와_최신자료일을_유지한다() throws Exception {
        jdbc.update("delete from protected_area");
        long representative = area("TEST_PUBLIC", "가상 합친 보호지역", "가상 출처", "2026-04-01", 128, 128.01);
        area("TEST_PUBLIC", "가상 합친 보호지역", "가상 출처", "2026-01-01", 127, 127.006);
        area("TEST_PUBLIC", "가상 합친 보호지역", "가상 출처", "2026-02-01", 127.004, 127.008);
        area("TEST_PUBLIC", "가상 합친 보호지역", "가상 출처", "2026-03-01", 127.008, 127.01);
        String original = originalAreasHash();
        String detail = body(CORP, "/api/v1/regions/" + A);
        double area = number(detail, "$.areaKm2");

        for (String response : List.of(detail, body(CORP, "/api/v1/regions/summary?codes=" + A + "," + B),
                body(CORP, "/api/v1/regions/" + A))) {
            assertThat(JsonPath.<List<?>>read(response, "$.protectedAreas")).hasSize(1);
            assertThat(number(response, "$.protectedAreas[0].id")).isEqualTo(representative);
            assertThat(JsonPath.<String>read(response, "$.protectedAreas[0].name")).isEqualTo("가상 합친 보호지역");
            assertThat(JsonPath.<String>read(response, "$.protectedAreas[0].source")).isEqualTo("가상 출처");
            assertThat(JsonPath.<String>read(response, "$.protectedAreas[0].asOf")).isEqualTo("2026-04-01");
            assertThat(number(response, "$.protectedAreas[0].overlapKm2")).isCloseTo(area, within(0.00001));
            assertThat(number(response, "$.protectedTotal.designations")).isEqualTo(1);
            assertThat(number(response, "$.protectedTotal.overlapKm2")).isCloseTo(area, within(0.00001));
        }
        assertThat(number(detail, "$.protectedAreas[0].shareOfRegion")).isCloseTo(1, within(0.00001));
        assertThat(jdbc.queryForObject("select count(*) from protected_area", Integer.class)).isEqualTo(4);
        assertThat(originalAreasHash()).isEqualTo(original);
    }

    @Test
    void 떨어진조각을_한건으로_표시하되_구멍면적과_조각사이_빈곳은_합계에_넣지_않는다() throws Exception {
        jdbc.update("delete from protected_area");
        String withHole = """
                POLYGON((127 37,127.008 37,127.008 37.01,127 37.01,127 37),
                        (127.002 37.002,127.002 37.008,127.006 37.008,127.006 37.002,127.002 37.002))
                """;
        String detached = "POLYGON((127.009 37,127.01 37,127.01 37.01,127.009 37.01,127.009 37))";
        area("TEST_PUBLIC", "가상 구멍 있는 보호지역", "가상 출처", "2026-01-01", withHole);
        area("TEST_PUBLIC", "가상 구멍 있는 보호지역", "가상 출처", "2026-01-01", detached);
        double expected = jdbc.queryForObject("""
                select (ST_Area(ST_GeomFromText(?,4326)::geography)
                       +ST_Area(ST_GeomFromText(?,4326)::geography))/1000000
                """, Double.class, withHole, detached);
        String original = originalAreasHash();
        String detail = body(CORP, "/api/v1/regions/" + A);

        assertThat(JsonPath.<List<?>>read(detail, "$.protectedAreas")).hasSize(1);
        assertThat(number(detail, "$.protectedTotal.designations")).isEqualTo(1);
        assertThat(number(detail, "$.protectedAreas[0].overlapKm2")).isCloseTo(expected, within(0.00001));
        assertThat(number(detail, "$.protectedTotal.overlapKm2")).isCloseTo(expected, within(0.00001));
        assertThat(number(detail, "$.protectedTotal.shareOfRegion")).isCloseTo(0.66, within(0.0001));
        assertThat(originalAreasHash()).isEqualTo(original);
    }

    @Test
    void 표시그룹은_종류와_출처와_정확한문자열을_구분하고_빈칸은_원본별로_남긴다() throws Exception {
        jdbc.update("delete from protected_area");
        area("TEST_PUBLIC", "가상 동명", "가상 출처 A", "2026-01-01", 127, 127.01);
        area("TEST_PUBLIC", "가상 동명", "가상 출처 A", "2026-02-01", 127, 127.01);
        area("TEST_PUBLIC", "가상 동명", "가상 출처 B", "2026-01-01", 127, 127.01);
        area("NATIONAL_PARK_3KM", "가상 동명", "가상 출처 A", "2026-01-01", 127, 127.01);
        area("NATIONAL_PARK_3KM", "가상 동명", "가상 출처 A", "2026-02-01", 127, 127.01);
        area("TEST_PRIVATE", "가상 동명", "가상 출처 A", "2026-01-01", 127, 127.01);
        List<Long> independent = new ArrayList<>();
        independent.add(area("TEST_PUBLIC", "가상 동명 ", "가상 출처 A", "2026-01-01", 127, 127.01));
        independent.add(area("TEST_PUBLIC", "가상 동명", "가상 출처 A ", "2026-01-01", 127, 127.01));
        for (String blank : List.of("", "   ")) {
            for (int repeat = 0; repeat < 2; repeat++) {
                independent.add(area("TEST_PUBLIC", blank, "가상 출처 A", "2026-01-01", 127, 127.01));
                independent.add(area("TEST_PUBLIC", "가상 별개", blank, "2026-01-01", 127, 127.01));
            }
        }
        String original = originalAreasHash();
        String detail = body(CORP, "/api/v1/regions/" + A);
        List<Map<String, Object>> rows = JsonPath.read(detail, "$.protectedAreas");

        assertThat(rows).hasSize(13);
        assertThat(rows).extracting(row -> row.get("kind")).doesNotContain("TEST_PRIVATE");
        assertThat(rows.stream().filter(row -> "NATIONAL_PARK_3KM".equals(row.get("kind"))).count()).isEqualTo(1);
        assertThat(rows).extracting(row -> ((Number) row.get("id")).longValue())
                .doesNotHaveDuplicates().containsAll(independent);
        assertThat(number(detail, "$.protectedTotal.designations")).isEqualTo(12);
        assertThat(number(detail, "$.protectedTotal.overlapKm2")).isCloseTo(number(detail, "$.areaKm2"), within(0.00001));
        assertThat(number(detail, "$.protectedTotal.shareOfRegion")).isCloseTo(1, within(0.00001));
        assertThat(originalAreasHash()).isEqualTo(original);
    }

    @Test
    void 이름_미제공과_이름_없는_대체이름은_서로다른_원본을_합치지_않는다() throws Exception {
        jdbc.update("delete from protected_area");
        List<Long> originals = new ArrayList<>();
        for (String name : List.of("이름 미제공 국립공원", "이름 없는 습지보호지역")) {
            for (int repeat = 0; repeat < 2; repeat++) {
                originals.add(area("TEST_PUBLIC", name, "가상 출처", "2026-01-01", 127, 127.01));
            }
        }
        String original = originalAreasHash();
        String detail = body(CORP, "/api/v1/regions/" + A);
        List<Map<String, Object>> rows = JsonPath.read(detail, "$.protectedAreas");

        assertThat(rows).hasSize(4);
        assertThat(rows).extracting(row -> ((Number) row.get("id")).longValue())
                .containsExactlyInAnyOrderElementsOf(originals);
        assertThat(number(detail, "$.protectedTotal.designations")).isEqualTo(4);
        assertThat(number(detail, "$.protectedTotal.overlapKm2")).isCloseTo(number(detail, "$.areaKm2"), within(0.00001));
        assertThat(originalAreasHash()).isEqualTo(original);
    }

    @Test
    void 공원_참고버퍼만_남으면_자료없음이고_실제자료의_미교차는_영건이다() throws Exception {
        mvc.perform(as(CORP, "/api/v1/regions/" + EMPTY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.protectedLayer").value(true))
                .andExpect(jsonPath("$.protectedAreas.length()").value(0))
                .andExpect(jsonPath("$.protectedTotal.designations").value(0))
                .andExpect(jsonPath("$.protectedTotal.overlapKm2").value(0))
                .andExpect(jsonPath("$.dataStatus.protectedAreas").value("AVAILABLE"));
        jdbc.update("update protected_kind set is_public=false where code='TEST_PUBLIC'");
        mvc.perform(as(CORP, "/api/v1/regions/" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.protectedLayer").value(false))
                .andExpect(jsonPath("$.protectedAreas.length()").value(0))
                .andExpect(jsonPath("$.protectedTotal").isEmpty())
                .andExpect(jsonPath("$.dataStatus.protectedAreas").value("NO_DATA"));
    }

    @Test
    void 보호종은_실제관측만_고유종으로_세고_등급순_다섯장만_반환한다() throws Exception {
        mvc.perform(as(CORP, "/api/v1/regions/" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.species.endangeredCount").value(8)).andExpect(jsonPath("$.species.grade1").value(4))
                .andExpect(jsonPath("$.species.grade2").value(4));
        String cards = body(CORP, "/api/v1/regions/species?codes=" + A);
        assertThat(JsonPath.<List<String>>read(cards, "$[*].ktsn")).containsExactly("101", "102", "103", "999", "104");
        assertThat(cards).doesNotContain("888", "geom", "coordinates", "distance", "observationCount", "127.005");
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A + "," + A))
                .andExpect(status().isOk()).andExpect(content().json(cards))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void 미매칭_관측만_있으면_자료없음이며_영종이나_최근연도로_반영하지_않는다() throws Exception {
        jdbc.update("delete from species_observation");
        unmatchedObservation(2025, 127.005);
        mvc.perform(as(CORP, "/api/v1/regions/" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.species.status").value("NO_RECORDS"))
                .andExpect(jsonPath("$.dataStatus.observations").value("NO_RECORDS"))
                .andExpect(jsonPath("$.species.endangeredCount").isEmpty())
                .andExpect(jsonPath("$.species.grade1").isEmpty()).andExpect(jsonPath("$.species.grade2").isEmpty())
                .andExpect(jsonPath("$.species.lastObservedYear").isEmpty());
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0))
                .andExpect(header().string("X-Terre-Observation-Status", "NO_RECORDS"));
    }

    @Test
    void 최근_미매칭_관측은_정상_매칭된_종의_최근연도를_바꾸지_않는다() throws Exception {
        jdbc.update("update species_observation set observed_on='2024-01-01'");
        unmatchedObservation(2026, 127.005);
        for (String path : List.of("/api/v1/regions/" + A, "/api/v1/regions/summary?codes=" + A + "," + B)) {
            mvc.perform(as(CORP, path)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.species.status").value("AVAILABLE"))
                    .andExpect(jsonPath("$.species.endangeredCount").value(8))
                    .andExpect(jsonPath("$.species.grade1").value(4)).andExpect(jsonPath("$.species.grade2").value(4))
                    .andExpect(jsonPath("$.species.lastObservedYear").value(2024));
        }
    }

    @Test
    void 매칭된_일반종은_보호등급이_없어도_AVAILABLE과_영종을_유지한다() throws Exception {
        jdbc.update("update species_observation set observed_on='2024-01-01' where project_id=100 and ktsn='900'");
        unmatchedObservation(2026, 127.015);
        mvc.perform(as(CORP, "/api/v1/regions/" + B)).andExpect(status().isOk())
                .andExpect(jsonPath("$.species.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.species.endangeredCount").value(0))
                .andExpect(jsonPath("$.species.grade1").value(0)).andExpect(jsonPath("$.species.grade2").value(0))
                .andExpect(jsonPath("$.species.lastObservedYear").value(2024));
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + B)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0))
                .andExpect(header().string("X-Terre-Observation-Status", "AVAILABLE"));
    }

    @Test
    void 지역_집계는_기업과_생성자에_관계없이_공통이고_소속검증은_유지한다() throws Exception {
        String expected = body(CORP, "/api/v1/regions/species?codes=" + A);
        for (Actor actor : List.of(CORP, OTHER, CONSULTANT, new Actor(400, MemberRole.CONSULTANT, null), ADMIN)) {
            mvc.perform(as(actor, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                    .andExpect(content().json(expected)).andExpect(header().string("Cache-Control", "no-store"));
            mvc.perform(as(actor, "/api/v1/regions/" + A)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.species.endangeredCount").value(8))
                    .andExpect(jsonPath("$.species.note").value("등록된 관측 기록 기준입니다. 서식 부재나 안전함을 뜻하지 않습니다."));
        }
        mvc.perform(as(new Actor(100, MemberRole.CORP, null), "/api/v1/regions/" + A))
                .andExpect(status().isForbidden());
    }

    @Test
    void 자기_관측이_없어도_다른기업_관측을_집계하되_프로젝트와_정밀정보는_반환하지_않는다() throws Exception {
        jdbc.update("delete from species_observation where project_id=100");
        String detail = body(CORP, "/api/v1/regions/" + A);
        assertThat(number(detail, "$.species.endangeredCount")).isEqualTo(1);
        assertThat(JsonPath.<String>read(detail, "$.species.status")).isEqualTo("AVAILABLE");
        String cards = body(CORP, "/api/v1/regions/species?codes=" + A);
        assertThat(JsonPath.<List<String>>read(cards, "$[*].ktsn")).containsExactly("999");
        assertThat(JsonPath.read(detail, "$.species").toString() + cards)
                .doesNotContain("projectId", "orgId", "createdBy", "observedOn", "species_name", "127.005", "37.005");
        mvc.perform(as(CORP, "/api/v1/projects/200")).andExpect(status().isForbidden());
        mvc.perform(as(CORP, "/api/v1/projects/200/observations/points")).andExpect(status().isForbidden());
    }

    @Test
    void 같은종의_다른기업_관측과_겹친지역은_중복집계하지_않고_최근연도는_공통자료를_반영한다() throws Exception {
        observation(200, 101, 127.005, 37.005);
        jdbc.update("update species_observation set observed_on='2024-01-01' where project_id=100");
        String merged = body(OTHER, "/api/v1/regions/summary?codes=" + A + "," + C + "," + A);
        assertThat(number(merged, "$.species.endangeredCount")).isEqualTo(8);
        assertThat(number(merged, "$.species.grade1")).isEqualTo(4);
        assertThat(number(merged, "$.species.lastObservedYear")).isEqualTo(2026);
        assertThat(JsonPath.<List<String>>read(body(OTHER, "/api/v1/regions/species?codes=" + A + "," + C), "$[*].ktsn"))
                .containsExactly("101", "102", "103", "999", "104");
    }

    @Test
    void 사진의_주소_저작자_라이선스를_함께_검증한다() throws Exception {
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].photoUrl").value("https://images.example.test/101.jpg"))
                .andExpect(jsonPath("$[0].photoCredit").value("가상 작가 · CC BY-SA 4.0 · 위키미디어 공용"))
                .andExpect(jsonPath("$[0].photoPage").value("https://example.test/photo101"))
                .andExpect(jsonPath("$[1].photoUrl").isEmpty()).andExpect(jsonPath("$[1].photoCredit").isEmpty())
                .andExpect(header().string("X-Terre-Photo-Status", "AVAILABLE"));
        jdbc.update("update species set photo_page=null where ktsn='101'");
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                .andExpect(header().string("X-Terre-Photo-Status", "NO_DATA"))
                .andExpect(jsonPath("$[0].photoUrl").isEmpty());
    }

    @Test
    void 사진_없음과_잘못된_주소와_브라우저_불러오기_실패용_자료를_구분해_인계한다() throws Exception {
        for (String url : List.of("http://images.example.test/a.jpg", "not-a-url",
                "https://user:password@images.example.test/a.jpg")) {
            jdbc.update("update species set photo_url=? where ktsn='101'", url);
            mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].photoUrl").isEmpty())
                    .andExpect(jsonPath("$[0].photoCredit").isEmpty())
                    .andExpect(jsonPath("$[0].photoPage").isEmpty())
                    .andExpect(header().string("X-Terre-Photo-Status", "NO_DATA"));
        }
        jdbc.update("update species set photo_url=null,photo_credit=null,photo_page=null where ktsn='101'");
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].photoUrl").isEmpty())
                .andExpect(header().string("X-Terre-Photo-Status", "NO_DATA"));
        // 형식이 맞는 HTTPS 주소의 실제 로딩 실패는 118번에서 확인하며 API는 외부 사진을 조회하지 않는다.
        jdbc.update("update species set photo_url=?,photo_credit=?,photo_page=? where ktsn='101'",
                "https://photo-unavailable.invalid/example.jpg", "가상 작가 · CC BY 4.0 · 위키미디어 공용",
                "https://commons.wikimedia.org/wiki/File:Fixture.jpg");
        String response = mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].photoUrl").value("https://photo-unavailable.invalid/example.jpg"))
                .andExpect(header().string("X-Terre-Photo-Status", "AVAILABLE"))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("geom", "latitude", "longitude", "coordinates");
    }

    @Test
    void 촬영자_없는_사진은_전체를_숨기며_정상출처와_필드숨김은_유지한다() throws Exception {
        for (String credit : List.of(" · CC BY 4.0 · 위키미디어 공용", "   · CC BY 4.0 · 출처",
                "\t · CC BY 4.0 · 출처", "\u00a0 · CC BY 4.0 · 출처", "CC BY 4.0", "CC BY 4.0 · 위키미디어 공용",
                "작가 · CC BY-NC 4.0 · 출처")) {
            jdbc.update("update species set photo_credit=? where ktsn='101'", credit);
            mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].photoUrl").isEmpty()).andExpect(jsonPath("$[0].photoCredit").isEmpty())
                    .andExpect(jsonPath("$[0].photoPage").isEmpty())
                    .andExpect(header().string("X-Terre-Photo-Status", "NO_DATA"));
        }
        mvc.perform(as(CORP, "/api/v1/regions/" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus.photos").value("NO_DATA"));
        jdbc.update("update species set photo_credit=? where ktsn='101'", "작가 A · 작가 B · CC BY 4.0 · 출처");
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].photoUrl").value("https://images.example.test/101.jpg"))
                .andExpect(header().string("X-Terre-Photo-Status", "AVAILABLE"));
        setting("species.card_fields.CORP", "ktsn,photoUrl");
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].photoUrl").isEmpty()).andExpect(jsonPath("$[0].photoCredit").doesNotExist())
                .andExpect(jsonPath("$[0].photoPage").doesNotExist())
                .andExpect(header().string("X-Terre-Photo-Status", "HIDDEN"));
    }

    @Test
    void 표시설정은_서버에서_즉시_반영하고_허용목록_밖_항목을_노출하지_않는다() throws Exception {
        setting("species.card_fields.CORP", "ktsn,koreanName");
        String cards = body(CORP, "/api/v1/regions/species?codes=" + A);
        List<Map<String,Object>> list = JsonPath.read(cards, "$");
        list.forEach(card -> assertThat(card).containsOnlyKeys("ktsn", "koreanName"));
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                .andExpect(header().string("X-Terre-Settings-Status", "CONFIGURED"))
                .andExpect(header().string("X-Terre-Photo-Status", "HIDDEN"));
        setting("species.card_fields.CORP", "ktsn,geom");
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0)).andExpect(header().string("X-Terre-Settings-Status", "INVALID"));
        assertThat(JsonPath.<List<?>>read(body(OTHER, "/api/v1/regions/species?codes=" + A), "$")).isEmpty();
        assertThat(JsonPath.<List<?>>read(body(ADMIN, "/api/v1/regions/species?codes=" + A), "$")).hasSize(5);
    }

    @Test
    void 이슈무료범위와_과거종무료flag는_지도종전체를_잠그지않는다() throws Exception {
        setting("species.free_access", "false");
        setting("plan.paywall_enabled", "true");
        setting("plan.free.issue_groups", "FIRST");
        setting("plan.free.issue_limit", "0");
        mvc.perform(as(CORP, "/api/v1/regions/" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.species.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.species.endangeredCount").value(8)).andExpect(jsonPath("$.species.lastObservedYear").value(2026));
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5)).andExpect(header().string("X-Terre-Observation-Status", "AVAILABLE"));
        assertThat(JsonPath.<List<?>>read(body(OTHER, "/api/v1/regions/species?codes=" + A), "$")).hasSize(5);
    }

    @Test
    void 관측_없음과_보호종_영과_고도_일부없음을_구분한다() throws Exception {
        mvc.perform(as(CORP, "/api/v1/regions/" + EMPTY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.species.status").value("NO_RECORDS"))
                .andExpect(jsonPath("$.species.endangeredCount").isEmpty()).andExpect(jsonPath("$.elevation").isEmpty());
        mvc.perform(as(CORP, "/api/v1/regions/" + B)).andExpect(status().isOk())
                .andExpect(jsonPath("$.species.status").value("AVAILABLE")).andExpect(jsonPath("$.species.endangeredCount").value(0));
        mvc.perform(as(CORP, "/api/v1/regions/summary?codes=" + A + "," + EMPTY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.elevation").isEmpty()).andExpect(jsonPath("$.dataStatus.elevation").value("PARTIAL"));
        jdbc.update("delete from species_observation");
        mvc.perform(as(CORP, "/api/v1/regions/species?codes=" + A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0)).andExpect(header().string("X-Terre-Observation-Status", "NO_DATA"));
    }

    @Test
    void 고도_행이_있어도_유효셀이_전부_없으면_NO_DATA이고_일부만_있으면_PARTIAL이다() throws Exception {
        jdbc.update("insert into region_elevation(region_code,min_m,max_m,mean_m,cells,source) values (?,null,null,null,0,'가상 DEM')", EMPTY);
        mvc.perform(as(CORP, "/api/v1/regions/" + EMPTY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.elevation").isEmpty())
                .andExpect(jsonPath("$.dataStatus.elevation").value("NO_DATA"));
        mvc.perform(as(CORP, "/api/v1/regions/summary?codes=" + A + "," + EMPTY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.elevation").isEmpty())
                .andExpect(jsonPath("$.dataStatus.elevation").value("PARTIAL"));
        jdbc.update("update region_elevation set cells=0 where region_code=?", B);
        mvc.perform(as(CORP, "/api/v1/regions/summary?codes=" + B + "," + EMPTY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.elevation").isEmpty())
                .andExpect(jsonPath("$.dataStatus.elevation").value("NO_DATA"));
    }

    @Test
    void 잘못된_입력은_400_없는_지역은_404_로그인_없음은_401이다() throws Exception {
        String tooMany = IntStream.range(100, 121).mapToObj(String::valueOf).collect(Collectors.joining(","));
        for (String codes : List.of("", "abc", A + ",", tooMany, "11," + A, "11200," + A)) {
            for (String route : List.of("summary", "species")) {
                mvc.perform(as(CORP, "/api/v1/regions/" + route).queryParam("codes", codes))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
            }
        }
        mvc.perform(as(CORP, "/api/v1/regions/summary")).andExpect(status().isBadRequest());
        mvc.perform(as(CORP, "/api/v1/regions/999999")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REGION_NOT_FOUND"));
        mvc.perform(as(CORP, "/api/v1/regions").queryParam("q", "가".repeat(101))).andExpect(status().isBadRequest());
        for (String path : List.of("", "/list", "/" + A, "/summary?codes=" + A, "/species?codes=" + A)) {
            mvc.perform(get("/api/v1/regions" + path)).andExpect(status().isUnauthorized());
        }
    }

    private MockHttpServletRequestBuilder as(Actor actor, String path) {
        var jwt = Jwt.withTokenValue("test-only").header("alg", "none").subject(String.valueOf(actor.memberId())).build();
        var token = new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + actor.role())), actor);
        return get(path).with(authentication(token));
    }
    private String body(Actor actor, String path) throws Exception {
        return mvc.perform(as(actor, path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
    private double number(String body, String path) { return JsonPath.<Number>read(body, path).doubleValue(); }
    private org.assertj.core.data.Offset<Double> within(double value) { return org.assertj.core.data.Offset.offset(value); }
    private void setting(String key, String value) {
        jdbc.update("insert into app_setting(key,value) values (?,?) on conflict(key) do update set value=excluded.value", key, value);
    }
    private String polygon(double west, double east) {
        return "POLYGON((" + west + " 37," + east + " 37," + east + " 37.01," + west + " 37.01," + west + " 37))";
    }
    private void region(String code, String name, String level, String parent, double west, double east) {
        jdbc.update("insert into admin_region(code,name,full_name,level,parent_code,geom,source) values (?,?,?,?,?,ST_Multi(ST_GeomFromText(?,4326)),?)",
                code, name, "가상도 가상시 " + name, level, parent, polygon(west, east), "가상 경계");
    }
    private void kind(String code, boolean visible) {
        jdbc.update("insert into protected_kind(code,name,is_public) values (?,?,?)", code, "가상 " + code, visible);
    }
    private void area(String kind, String name, double west, double east) {
        jdbc.update("insert into protected_area(kind,name,geom,source,source_date) values (?,?,ST_Multi(ST_GeomFromText(?,4326)),?,'2026-01-01')",
                kind, name, polygon(west, east), "가상 보호지역");
    }
    private long area(String kind, String name, String source, String sourceDate, double west, double east) {
        return area(kind, name, source, sourceDate, polygon(west, east));
    }
    private long area(String kind, String name, String source, String sourceDate, String polygon) {
        return jdbc.queryForObject("""
                insert into protected_area(kind,name,geom,source,source_date)
                values (?,?,ST_Multi(ST_GeomFromText(?,4326)),?,cast(? as date)) returning id
                """, Long.class, kind, name, polygon, source, sourceDate);
    }
    private String originalAreasHash() {
        return jdbc.queryForObject("""
                select md5(coalesce(string_agg(row_to_json(p)::text,'' order by p.id),'')) from protected_area p
                """, String.class);
    }
    private void species(int id, String grade) {
        jdbc.update("insert into species(ktsn,korean_name,scientific_name,taxon_group,endangered_grade,source) values (?,?,?,?,?,?)",
                String.valueOf(id), "가상종" + id, "Test species " + id, "BIRD", grade, "가상 종 목록");
    }
    private void unmatchedObservation(int year, double lng) {
        jdbc.update("""
                insert into species_observation(project_id,upload_no,row_no,species_name,ktsn,grade,observed_on,observed_precision,geom)
                values (100,1,9900,'가상 미매칭종',null,null,?::date,'DAY',ST_SetSRID(ST_MakePoint(?,37.005),4326))
                """, year + "-01-01", lng);
    }
    private void observation(long project, int species, double lng, double lat) {
        jdbc.update("""
                insert into species_observation(project_id,upload_no,row_no,species_name,ktsn,observed_on,observed_precision,geom)
                values (?,1,?,?,?,'2026-01-01','DAY',ST_SetSRID(ST_MakePoint(?,?),4326))
                """, project, species, "가상종" + species, String.valueOf(species), lng, lat);
    }
    private static Path emptyDirectory() {
        try { return Files.createTempDirectory("terre-region-test-"); }
        catch (IOException e) { throw new IllegalStateException(e); }
    }
}
