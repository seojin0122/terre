package kr.terre.domain.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import kr.terre.TerreProperties;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.security.config.SecurityConfig;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 전용 PostGIS DB의 임시 스키마에 가상 도형만 넣어 공개 지도 응답을 확인한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MapTileIntegrationTest {

    private static final String SCHEMA = "map_tile_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Path COMPANY_DIR = emptyDirectory();
    private static final String TILE = "/api/v1/tiles/%s/10/873/398.mvt";
    private static final String MVT_TYPE = "application/vnd.mapbox-vector-tile";
    private static final String PUBLIC = "TEST_PUBLIC";
    private static final String PRIVATE = "TEST_PRIVATE";
    private static final String BUFFER = "NATIONAL_PARK_3KM";
    private static final String POLYGON = "POLYGON((126.99 36.99,127.01 36.99,127.01 37.01,126.99 37.01,126.99 36.99))";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TerreProperties properties;

    // 공개 경로에서 로그인 저장소까지 접근하지 않는지 확인하고 Redis 서버 의존을 없앤다.
    @MockitoBean
    TokenStore tokenStore;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://[^/]+/terre_tiles_test(?:\\?.*)?")) {
            throw new IllegalStateException("SPRING_DATASOURCE_URL에 terre_tiles_test 전용 PostGIS DB를 지정해 주세요");
        }
        registry.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?")
                + "currentSchema=" + SCHEMA + ",public");
        registry.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", ""));
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        registry.add("terre.company-dir", COMPANY_DIR::toString);
    }

    @BeforeEach
    void 가상_공개_비공개_버퍼와_행정경계를_준비한다() {
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        jdbc.update("delete from protected_area");
        jdbc.update("delete from protected_kind");
        jdbc.update("delete from admin_region");
        jdbc.update("delete from data_source");
        kind(PUBLIC, "가상 공개 종류", 10, true, false, false, "가상 민감 유형", "가상 종류 출처", "2026-01-01");
        kind(PRIVATE, "가상 비공개 종류", 20, false, true, true, null, "가상 비공개 출처", null);
        kind(BUFFER, "가상 공원 주변 3km", 30, true, true, false, null, null, null);
        area(PUBLIC, "가상 공개 도형", "가상 도형 출처", "2026-02-01");
        area(PRIVATE, "가상 비공개 도형", "가상 비공개 도형 출처", "2026-02-01");
        area(BUFFER, "가상 버퍼 도형", "가상 버퍼 도형 출처", "2026-02-02");
        region("IT_SGG", "가상 시군구", "가상도 가상시", "SGG");
        region("IT_EMD", "가상 읍면동", "가상도 가상시 가상동", "EMD");
        jdbc.update("""
                insert into data_source (code, name, provider, license, as_of, used_for)
                values (?, ?, ?, ?, ?, ?)
                """, "NP_BUFFER", "가상 버퍼 자료", "가상 제공 기관", "가상 이용 조건", "2026-03-03", "가상 지도 테스트");
        // 어느 자료원에서 온 종류인지는 표의 칸이 정한다(V29). 전에는 어댑터 코드에 박혀 있었다.
        jdbc.update("update protected_kind set data_source_code = ? where code = ?", "NP_BUFFER", BUFFER);
        prepareProtectedDisplay();
    }

    @AfterAll
    void 임시_스키마와_빈_폴더를_지운다() throws IOException {
        // 스키마 이름은 위에서 만든 UUID뿐이며 public의 테이블은 건드리지 않는다.
        jdbc.execute("drop schema " + SCHEMA + " cascade");
        Files.deleteIfExists(COMPANY_DIR);
    }

    @Test
    void 공개_종류만_정렬해_표시하고_메타데이터_우선순위와_버퍼_점선을_보낸다() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/layers"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.revision").isNotEmpty())
                .andExpect(jsonPath("$.layers.length()").value(2))
                .andExpect(jsonPath("$.layers[0].code").value(PUBLIC))
                .andExpect(jsonPath("$.layers[0].name").value("가상 공개 종류"))
                .andExpect(jsonPath("$.layers[0].color").value("#123456"))
                .andExpect(jsonPath("$.layers[0].defaultOn").value(false))
                .andExpect(jsonPath("$.layers[0].sensitiveArea").value(false))
                .andExpect(jsonPath("$.layers[0].sensitiveType").value("가상 민감 유형"))
                .andExpect(jsonPath("$.layers[0].source").value("가상 종류 출처"))
                .andExpect(jsonPath("$.layers[0].refDate").value("2026-01-01"))
                .andExpect(jsonPath("$.layers[0].dashed").value(false))
                .andExpect(jsonPath("$.layers[1].code").value(BUFFER))
                .andExpect(jsonPath("$.layers[1].dashed").value(true))
                .andExpect(jsonPath("$.layers[1].source").value("가상 제공 기관 · 가상 버퍼 도형 출처"))
                .andExpect(jsonPath("$.layers[1].refDate").value("2026-02-02"))
                .andReturn();
        assertThat(revision()).isEqualTo(revision(result));

        jdbc.update("delete from protected_area where kind = ?", BUFFER);
        mvc.perform(get("/api/v1/layers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.layers[1].source").value("가상 제공 기관 · 가상 버퍼 자료"))
                .andExpect(jsonPath("$.layers[1].refDate").value("2026-03-03"));
    }

    @Test
    void 브이월드_출처에는_기관을_붙이고_기관이_이미_있는_버퍼_출처는_중복하지_않는다() throws Exception {
        jdbc.update("update protected_kind set code = ?, source = null, ref_date = null where code = ?", "NATIONAL_PARK", PUBLIC);
        jdbc.update("update protected_area set kind = ?, source = ? where kind = ?",
                "NATIONAL_PARK", "브이월드 국립공원(LT_C_WGISNPGUG)", PUBLIC);
        jdbc.update("""
                insert into data_source (code, name, provider, license, as_of, used_for)
                values (?, ?, ?, ?, ?, ?)
                """, "PROTECTED_VWORLD", "가상 브이월드 자료", "국토교통부(브이월드 제공)", "가상 이용 조건", "2026-03-03", "가상 지도 테스트");
        jdbc.update("update protected_kind set data_source_code = ? where code = ?", "PROTECTED_VWORLD", "NATIONAL_PARK");
        jdbc.update("update data_source set provider = ? where code = ?", "국립공원공단", "NP_BUFFER");
        jdbc.update("update protected_area set source = ? where kind = ?", "국립공원공단 가상 버퍼 출처", BUFFER);

        mvc.perform(get("/api/v1/layers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.layers[0].source").value("국토교통부(브이월드 제공) · 브이월드 국립공원(LT_C_WGISNPGUG)"))
                .andExpect(jsonPath("$.layers[0].refDate").value("2026-02-01"))
                .andExpect(jsonPath("$.layers[1].source").value("국립공원공단 가상 버퍼 출처"));
    }

    @Test
    void 도형_메타데이터가_없는_종류는_연결된_자료원의_출처와_기준일을_쓴다() throws Exception {
        jdbc.update("delete from protected_area where kind in (?, ?)", PUBLIC, BUFFER);
        jdbc.update("update protected_kind set code='NATIONAL_PARK', source=null, ref_date=null where code=?", PUBLIC);
        jdbc.update("""
                insert into data_source (code, name, provider, license, as_of, used_for)
                values (?, ?, ?, ?, ?, ?)
                """, "PROTECTED_VWORLD", "가상 브이월드 자료", "가상 브이월드 제공기관",
                "가상 이용 조건", "2026-04-04", "가상 지도 테스트");
        jdbc.update("update protected_kind set data_source_code=? where code='NATIONAL_PARK'", "PROTECTED_VWORLD");

        mvc.perform(get("/api/v1/layers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.layers[0].code").value("NATIONAL_PARK"))
                .andExpect(jsonPath("$.layers[0].source").value("가상 브이월드 제공기관 · 가상 브이월드 자료"))
                .andExpect(jsonPath("$.layers[0].refDate").value("2026-04-04"))
                .andExpect(jsonPath("$.layers[1].code").value(BUFFER))
                .andExpect(jsonPath("$.layers[1].source").value("가상 제공 기관 · 가상 버퍼 자료"))
                .andExpect(jsonPath("$.layers[1].refDate").value("2026-03-03"));
    }

    @Test
    void 실제_MVT의_레이어_속성과_다각형을_해석하고_비공개_도형은_제외한다() throws Exception {
        MvtLayer protectedLayer = tile("protected");
        assertThat(protectedLayer.features()).hasSize(2);
        assertThat(protectedLayer.features()).extracting(feature -> feature.properties().get("kind"))
                .containsExactlyInAnyOrder(PUBLIC, BUFFER);
        MvtFeature publicFeature = protectedLayer.features().stream()
                .filter(feature -> PUBLIC.equals(feature.properties().get("kind"))).findFirst().orElseThrow();
        assertThat(publicFeature.properties()).containsEntry("name", "가상 공개 도형")
                .containsEntry("kind_name", "가상 공개 종류");
        assertThat(publicFeature.properties().get("id")).isInstanceOf(Number.class);

        MvtLayer sgg = tile("sgg");
        assertThat(sgg.features()).hasSize(1);
        assertThat(sgg.features().get(0).properties()).containsEntry("code", "IT_SGG")
                .containsEntry("name", "가상 시군구").containsEntry("full_name", "가상도 가상시");
        MvtLayer emd = tile("emd");
        assertThat(emd.features()).hasSize(1);
        assertThat(emd.features().get(0).properties()).containsEntry("code", "IT_EMD")
                .containsEntry("name", "가상 읍면동").containsEntry("full_name", "가상도 가상시 가상동");
    }

    @Test
    void 같은_표시그룹의_겹친_인접조각은_내부경계_없는_한_피처이고_타일밖_최소id를_유지한다() throws Exception {
        jdbc.update("delete from protected_area");
        long representative = area(PUBLIC, "가상 합친 보호지역", "가상 원본 출처", "2026-01-01",
                rectangle(125, 125.01));
        area(PUBLIC, "가상 합친 보호지역", "가상 원본 출처", "2026-02-01", rectangle(126.99, 127));
        area(PUBLIC, "가상 합친 보호지역", "가상 원본 출처", "2026-02-02", rectangle(126.995, 127.005));
        area(PUBLIC, "가상 합친 보호지역", "가상 원본 출처", "2026-02-03", rectangle(127.005, 127.01));
        assertThat(jdbc.queryForObject("""
                select ST_Intersects(geom, ST_Transform(ST_TileEnvelope(10,873,398),4326))
                from protected_area where id=?
                """, Boolean.class, representative)).isFalse();
        String original = originalAreasHash();

        for (int repeat = 0; repeat < 2; repeat++) {
            MvtLayer layer = tile("protected");
            assertThat(layer.features()).hasSize(1);
            MvtFeature feature = layer.features().get(0);
            assertThat(((Number) feature.properties().get("id")).longValue()).isEqualTo(representative);
            assertThat(feature.properties()).containsEntry("name", "가상 합친 보호지역").containsEntry("kind", PUBLIC);
            // 겹침 조각이나 맞닿은 필지선을 그대로 모으면 여러 ring이 생긴다. 합집합의 사각 외곽만 남아야 한다.
            assertThat(polygonRingSizes(feature)).containsExactly(4);
            revision();
        }
        assertThat(jdbc.queryForObject("select count(*) from protected_area", Integer.class)).isEqualTo(4);
        assertThat(originalAreasHash()).isEqualTo(original);
    }

    @Test
    void 같은_표시그룹의_떨어진조각과_구멍은_합친_MVT에서도_보존한다() throws Exception {
        jdbc.update("delete from protected_area");
        area(PUBLIC, "가상 구멍 있는 보호지역", "가상 출처", "2026-01-01", """
                POLYGON((127 37,127.008 37,127.008 37.01,127 37.01,127 37),
                        (127.002 37.002,127.002 37.008,127.006 37.008,127.006 37.002,127.002 37.002))
                """);
        area(PUBLIC, "가상 구멍 있는 보호지역", "가상 출처", "2026-01-01",
                "POLYGON((127.009 37,127.01 37,127.01 37.01,127.009 37.01,127.009 37))");
        String original = originalAreasHash();

        List<MvtFeature> features = tile("protected").features();
        assertThat(features).hasSize(1);
        MvtFeature feature = features.get(0);
        assertThat(polygonRingSizes(feature)).containsExactlyInAnyOrder(4, 4, 4);
        List<Long> signedAreas = polygonSignedDoubleAreas(feature);
        // MVT는 외곽을 시계방향, 구멍을 반시계방향으로 기록한다. 외곽 두 개와 구멍 한 개를 구별한다.
        assertThat(signedAreas.stream().filter(area -> area > 0).count()).isEqualTo(2);
        assertThat(signedAreas.stream().filter(area -> area < 0).count()).isEqualTo(1);
        assertThat(originalAreasHash()).isEqualTo(original);
    }

    @Test
    void 단일_유효_MultiPolygon의_여러_섬과_구멍을_안정적으로_보존한다() throws Exception {
        jdbc.update("delete from protected_area");
        long representative = area(PUBLIC, "가상 다도해", "가상 섬 출처", "2026-01-01", islandsWithHoles(0, 31));
        assertThat(jdbc.queryForObject("select ST_IsValid(geom,0) from protected_area where id=?",
                Boolean.class, representative)).isTrue();
        assertThat(jdbc.queryForObject("select ST_NumGeometries(geom) from protected_area where id=?",
                Integer.class, representative)).isEqualTo(32);
        String original = originalAreasHash();

        prepareProtectedDisplay();

        byte[] first = tileResponse("protected").getResponse().getContentAsByteArray();
        List<MvtFeature> features = decodeTile(first).get(0).features();
        assertThat(features).hasSize(1);
        MvtFeature feature = features.get(0);
        assertPolygon(feature);
        assertThat(((Number) feature.properties().get("id")).longValue()).isEqualTo(representative);
        List<Long> areas = polygonSignedDoubleAreas(feature);
        assertThat(areas.stream().filter(value -> value > 0).count()).as("섬 외곽").isEqualTo(32);
        assertThat(areas.stream().filter(value -> value < 0).count()).as("섬 안의 구멍").isEqualTo(32);
        assertThat(polygonRingSizes(feature)).hasSize(64);
        assertThat(tileResponse("protected").getResponse().getContentAsByteArray()).isEqualTo(first);
        assertThat(originalAreasHash()).isEqualTo(original);
    }

    @Test
    void 여러_원본을_모은_유효한_분리_MultiPolygon도_한_표시항목으로_모든_섬을_보존한다() throws Exception {
        jdbc.update("delete from protected_area");
        long representative = area(PUBLIC, "가상 여러 원본 섬", "가상 섬 출처", "2026-01-01", islandsWithHoles(0, 15));
        area(PUBLIC, "가상 여러 원본 섬", "가상 섬 출처", "2026-02-01", islandsWithHoles(16, 31));
        assertThat(jdbc.queryForObject("select ST_IsValid(ST_CollectionExtract(ST_Collect(geom),3),0) from protected_area",
                Boolean.class)).isTrue();
        String original = originalAreasHash();

        prepareProtectedDisplay();

        MvtLayer layer = tile("protected");
        assertThat(layer.features()).hasSize(1);
        MvtFeature feature = layer.features().get(0);
        assertThat(((Number) feature.properties().get("id")).longValue()).isEqualTo(representative);
        List<Long> areas = polygonSignedDoubleAreas(feature);
        assertThat(areas.stream().filter(value -> value > 0).count()).isEqualTo(32);
        assertThat(areas.stream().filter(value -> value < 0).count()).isEqualTo(32);
        assertThat(polygonRingSizes(feature)).hasSize(64);
        assertThat(tile("protected").features().get(0).geometry()).isEqualTo(feature.geometry());
        assertThat(jdbc.queryForObject("select count(*) from protected_area", Integer.class)).isEqualTo(2);
        assertThat(originalAreasHash()).isEqualTo(original);
    }

    @Test
    void 단일_원본의_겹침과_공유선_MultiPolygon도_합집합으로_내부경계를_없앤다() throws Exception {
        // 원본이 한 행이어도 그 안의 여러 폴리곤이 겹치거나 선을 공유하면 그대로 보낼 수 없다.
        for (String second : List.of(rectangle(126.995, 127.01), rectangle(127, 127.01))) {
            jdbc.update("delete from protected_area");
            String multi = jdbc.queryForObject("""
                    select ST_AsText(ST_Collect(ST_GeomFromText(?,4326),ST_GeomFromText(?,4326)))
                    """, String.class, rectangle(126.99, 127), second);
            long representative = area(PUBLIC, "가상 단일 원본 내부 경계", "가상 출처", "2026-01-01", multi);
            assertThat(jdbc.queryForObject("select ST_IsValid(geom,0) from protected_area where id=?",
                    Boolean.class, representative)).as(second).isFalse();
            String original = originalAreasHash();

            prepareProtectedDisplay();

            MvtLayer layer = tile("protected");
            assertThat(layer.features()).as(second).hasSize(1);
            MvtFeature feature = layer.features().get(0);
            assertThat(((Number) feature.properties().get("id")).longValue()).isEqualTo(representative);
            assertThat(polygonRingSizes(feature)).as("겹침/공유선 대신 사각 외곽 하나: " + second).containsExactly(4);
            assertThat(polygonSignedDoubleAreas(feature)).hasSize(1).allMatch(value -> value > 0);
            assertThat(tile("protected").features().get(0).geometry()).isEqualTo(feature.geometry());
            assertThat(originalAreasHash()).isEqualTo(original);
        }
    }

    @Test
    void 문자_정규화와_대소문자가_다른_이름과_출처는_정확한_문자열별로_구분한다() throws Exception {
        jdbc.update("delete from protected_area");
        List<Long> representatives = new ArrayList<>();
        // 화면 밖의 더 작은 원본 번호도 같은 바이트의 이름·출처에만 대표 번호로 적용한다.
        long outside = area(PUBLIC, "가상 같은 이름", "\u00e9 출처", "2026-01-01", rectangle(125, 125.01));
        area(PUBLIC, "가상 같은 이름", "\u00e9 출처", "2026-02-01", POLYGON);
        representatives.add(outside);
        representatives.add(area(PUBLIC, "가상 같은 이름", "e\u0301 출처", "2026-01-01", POLYGON));
        representatives.add(area(PUBLIC, "가상 같은 이름", "\u00c9 출처", "2026-01-01", POLYGON));
        for (String name : List.of("\u00e9 구역", "e\u0301 구역", "\u00c9 구역")) {
            representatives.add(area(PUBLIC, name, "가상 고정 출처", "2026-01-01", POLYGON));
        }
        String original = originalAreasHash();

        prepareProtectedDisplay();

        List<MvtFeature> features = tile("protected").features();
        assertThat(features).hasSize(6);
        assertThat(features).extracting(feature -> ((Number) feature.properties().get("id")).longValue())
                .containsExactlyElementsOf(representatives);
        assertThat(features).extracting(feature -> feature.properties().get("name"))
                .contains("\u00e9 구역", "e\u0301 구역", "\u00c9 구역");
        assertThat(tile("protected").features()).isEqualTo(features);
        assertThat(jdbc.queryForObject("select count(*) from protected_area", Integer.class)).isEqualTo(7);
        assertThat(originalAreasHash()).isEqualTo(original);
    }

    @Test
    void 종류와_출처가_다르거나_이름과_출처가_비어있으면_별도피처로_유지하고_비공개는_숨긴다() throws Exception {
        jdbc.update("delete from protected_area");
        area(PUBLIC, "가상 동명", "가상 출처 A", "2026-01-01", POLYGON);
        area(PUBLIC, "가상 동명", "가상 출처 A", "2026-02-01", POLYGON);
        area(PUBLIC, "가상 동명", "가상 출처 B", "2026-01-01", POLYGON);
        area(BUFFER, "가상 동명", "가상 출처 A", "2026-01-01", POLYGON);
        area(BUFFER, "가상 동명", "가상 출처 A", "2026-02-01", POLYGON);
        area(PRIVATE, "가상 동명", "가상 출처 A", "2026-01-01", POLYGON);
        List<Long> independent = new ArrayList<>();
        for (String blank : List.of("", "   ")) {
            for (int repeat = 0; repeat < 2; repeat++) {
                independent.add(area(PUBLIC, blank, "가상 출처 A", "2026-01-01", POLYGON));
                independent.add(area(PUBLIC, "가상 별개", blank, "2026-01-01", POLYGON));
            }
        }
        String original = originalAreasHash();

        List<MvtFeature> features = tile("protected").features();
        assertThat(features).hasSize(11);
        assertThat(features).extracting(feature -> feature.properties().get("kind")).doesNotContain(PRIVATE);
        assertThat(features.stream().filter(feature -> BUFFER.equals(feature.properties().get("kind"))).count()).isEqualTo(1);
        assertThat(features.stream().filter(feature -> PUBLIC.equals(feature.properties().get("kind"))
                && "가상 동명".equals(feature.properties().get("name"))).count()).isEqualTo(2);
        assertThat(features).extracting(feature -> ((Number) feature.properties().get("id")).longValue())
                .doesNotHaveDuplicates().containsAll(independent);
        assertThat(originalAreasHash()).isEqualTo(original);
    }

    @Test
    void 행_수가_같아도_도형이_바뀌면_revision과_타일이_바뀐다() throws Exception {
        String beforeRevision = revision();
        byte[] beforeTile = tileResponse("protected").getResponse().getContentAsByteArray();
        Integer beforeCount = jdbc.queryForObject("select count(*) from active_protected_area", Integer.class);

        jdbc.update("update protected_area set geom = ST_Translate(geom, ?, ?) where kind = ?", 0.01, 0.0, PUBLIC);

        assertThat(jdbc.queryForObject("select count(*) from active_protected_area", Integer.class)).isEqualTo(beforeCount);
        assertThat(revision()).isNotEqualTo(beforeRevision);
        assertThat(Arrays.equals(tileResponse("protected").getResponse().getContentAsByteArray(), beforeTile))
                .as("도형을 바꾼 뒤의 MVT 본문").isFalse();
    }

    @Test
    void 대표id가_아닌_구성원만_바뀌어도_revision과_표시타일이_바뀌고_대표id는_유지한다() throws Exception {
        jdbc.update("delete from protected_area");
        long representative = area(PUBLIC, "가상 변경 보호지역", "가상 출처", "2026-01-01", rectangle(126.99, 127));
        long member = area(PUBLIC, "가상 변경 보호지역", "가상 출처", "2026-01-01", rectangle(127.01, 127.02));
        assertThat(member).isGreaterThan(representative);
        String beforeRevision = revision();
        byte[] beforeTile = tileResponse("protected").getResponse().getContentAsByteArray();
        String representativeGeometry = jdbc.queryForObject(
                "select encode(ST_AsEWKB(geom),'hex') from protected_area where id=?", String.class, representative);

        jdbc.update("update protected_area set geom=ST_Translate(geom,0.02,0) where id=?", member);
        String changedOriginal = originalAreasHash();

        assertThat(revision()).isNotEqualTo(beforeRevision);
        MvcResult response = tileResponse("protected");
        assertThat(Arrays.equals(response.getResponse().getContentAsByteArray(), beforeTile)).isFalse();
        List<MvtFeature> features = decodeTile(response.getResponse().getContentAsByteArray()).get(0).features();
        assertThat(features).hasSize(1);
        assertThat(((Number) features.get(0).properties().get("id")).longValue()).isEqualTo(representative);
        assertThat(jdbc.queryForObject("select encode(ST_AsEWKB(geom),'hex') from protected_area where id=?",
                String.class, representative)).isEqualTo(representativeGeometry);
        assertThat(jdbc.queryForObject("select count(*) from protected_area", Integer.class)).isEqualTo(2);
        assertThat(originalAreasHash()).isEqualTo(changedOriginal);
    }

    @Test
    void 주_타일_밖의_도형도_64칸_버퍼_안이면_MVT에_포함한다() throws Exception {
        jdbc.update("""
                WITH tile AS (SELECT ST_TileEnvelope(?, ?, ?) AS env),
                bounds AS (
                    SELECT env, (ST_XMax(env) - ST_XMin(env)) / 4096 AS step,
                           (ST_YMin(env) + ST_YMax(env)) / 2 AS center_y
                    FROM tile
                )
                UPDATE protected_area SET geom = ST_Multi(ST_Transform(ST_MakeEnvelope(
                    ST_XMax(b.env) + 16 * b.step, b.center_y - 16 * b.step,
                    ST_XMax(b.env) + 48 * b.step, b.center_y + 16 * b.step, 3857), 4326))
                FROM bounds b WHERE kind = ?
                """, 10, 873, 398, PUBLIC);
        assertThat(jdbc.queryForObject("""
                SELECT ST_Intersects(geom, ST_Transform(ST_TileEnvelope(?, ?, ?), 4326))
                FROM protected_area WHERE kind = ?
                """, Boolean.class, 10, 873, 398, PUBLIC)).as("주 타일과 겹치지 않는 버퍼 전용 도형").isFalse();

        assertThat(tile("protected").features()).extracting(feature -> feature.properties().get("kind"))
                .contains(PUBLIC);
    }

    @Test
    void 세계_동쪽_끝을_포함한_낮은_줌에서도_한국_가상_도형을_놓치지_않는다() throws Exception {
        String polygon = "POLYGON((126 36,128 36,128 38,126 38,126 36))";
        jdbc.update("update protected_area set geom = ST_Multi(ST_GeomFromText(?, 4326)) where kind = ?",
                polygon, PUBLIC);
        jdbc.update("update admin_region set geom = ST_Multi(ST_GeomFromText(?, 4326)) where code = ?", polygon, "IT_SGG");
        for (String layer : List.of("protected", "sgg")) {
            for (String coords : List.of("1/1/0", "2/3/1")) {
                String path = "/api/v1/tiles/" + layer + "/" + coords + ".mvt";
                MvcResult result = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
                List<MvtLayer> layers = decodeTile(result.getResponse().getContentAsByteArray());
                assertThat(layers).as(path).hasSize(1);
                String property = layer.equals("protected") ? "kind" : "code";
                assertThat(layers.get(0).features()).extracting(feature -> feature.properties().get(property))
                        .contains(layer.equals("protected") ? PUBLIC : "IT_SGG");
            }
        }
    }

    @Test
    void 공개_종류를_숨기면_옛_revision_요청에서도_목록과_타일에서_즉시_빠진다() throws Exception {
        String beforeRevision = revision();
        tile("protected");
        jdbc.update("update protected_kind set is_public = ? where code = ?", false, PUBLIC);

        mvc.perform(get("/api/v1/layers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.layers.length()").value(1))
                .andExpect(jsonPath("$.layers[0].code").value(BUFFER));
        assertThat(revision()).isNotEqualTo(beforeRevision);
        MvcResult result = mvc.perform(get(TILE.formatted("protected")).queryParam("v", beforeRevision))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn();
        assertThat(decodeTile(result.getResponse().getContentAsByteArray()).get(0).features())
                .extracting(feature -> feature.properties().get("kind")).containsExactly(BUFFER);
    }

    @Test
    void 피처가_없는_타일과_낮은_읍면동_줌은_빈_본문으로_200을_보낸다() throws Exception {
        for (String layer : List.of("protected", "sgg", "emd")) {
            MvcResult result = mvc.perform(get("/api/v1/tiles/" + layer + "/10/0/0.mvt"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MVT_TYPE))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, cachePolicy(layer)))
                    .andReturn();
            assertThat(result.getResponse().getContentAsByteArray()).isEmpty();
        }
        MvcResult lowZoom = mvc.perform(get("/api/v1/tiles/emd/8/218/99.mvt"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MVT_TYPE))
                .andReturn();
        assertThat(lowZoom.getResponse().getContentAsByteArray()).isEmpty();
    }

    @Test
    void 행정경계_DB_변경은_옛_ETag와_자료버전_요청에도_새_MVT를_보낸다() throws Exception {
        for (String layer : List.of("sgg", "emd")) {
            MvcResult first = tileResponse(layer);
            String etag = first.getResponse().getHeader(HttpHeaders.ETAG);
            assertThat(etag).isNotBlank();
            mvc.perform(get(TILE.formatted(layer)).header(HttpHeaders.IF_NONE_MATCH, etag))
                    .andExpect(status().isNotModified())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache, public"));

            jdbc.update("update admin_region set name = ? where code = ?", "새 경계 이름", "IT_" + layer.toUpperCase(java.util.Locale.ROOT));
            MvcResult changed = mvc.perform(get(TILE.formatted(layer)).queryParam("v", "old-version")
                            .header(HttpHeaders.IF_NONE_MATCH, etag))
                    .andExpect(status().isOk()).andReturn();
            assertThat(changed.getResponse().getHeader(HttpHeaders.ETAG)).isNotEqualTo(etag);
            assertThat(decodeTile(changed.getResponse().getContentAsByteArray()).get(0).features())
                    .extracting(feature -> feature.properties().get("name")).containsExactly("새 경계 이름");
        }
    }

    @Test
    void 없는_레이어와_잘못된_좌표는_404를_보낸다() throws Exception {
        for (String path : List.of("unknown/10/873/398", "protected/-1/0/0", "protected/19/0/0",
                "protected/10/-1/0", "protected/10/1024/0", "protected/10/0/-1", "protected/10/0/1024",
                "protected/not-a-number/0/0", "protected/10/2147483648/0", "protected/99999999999999999999/0/0")) {
            mvc.perform(get("/api/v1/tiles/" + path + ".mvt"))
                    .andExpect(status().isNotFound())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache, no-store, max-age=0, must-revalidate"))
                    .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                    .andExpect(jsonPath("$.code").value("MAP_TILE_NOT_FOUND"));
        }
    }

    @Test
    void 공개_GET은_불용_쿠키를_무시하고_회원_API와_POST는_인증을_요구한다() throws Exception {
        for (String value : List.of("not-a-jwt", expiredToken())) {
            Cookie cookie = new Cookie(SecurityConfig.TOKEN_COOKIE, value);
            for (String path : List.of("/api/v1/layers", TILE.formatted("protected"), TILE.formatted("sgg"), TILE.formatted("emd"))) {
                mvc.perform(get(path).cookie(cookie)).andExpect(status().isOk());
            }
        }
        verifyNoInteractions(tokenStore);
        for (String value : List.of("not-a-jwt", expiredToken())) {
            mvc.perform(get("/api/v1/me").cookie(new Cookie(SecurityConfig.TOKEN_COOKIE, value)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache, no-store, max-age=0, must-revalidate"))
                    .andExpect(header().doesNotExist(HttpHeaders.ETAG));
        }
        mvc.perform(post(TILE.formatted("protected"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/layers")).andExpect(status().isUnauthorized());
    }

    private void kind(String code, String name, int sort, boolean isPublic, boolean defaultOn,
                      boolean sensitiveArea, String sensitiveType, String source, String refDate) {
        jdbc.update("""
                insert into protected_kind
                    (code, name, sort, color, is_public, default_on, sensitive_area, sensitive_type, source, ref_date)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, cast(? as date))
                """, code, name, sort, "#123456", isPublic, defaultOn, sensitiveArea, sensitiveType, source, refDate);
    }

    private void area(String kind, String name, String source, String sourceDate) {
        jdbc.update("""
                insert into protected_area (name, kind, geom, source, source_date)
                values (?, ?, ST_Multi(ST_GeomFromText(?, 4326)), ?, cast(? as date))
                """, name, kind, POLYGON, source, sourceDate);
    }

    private long area(String kind, String name, String source, String sourceDate, String polygon) {
        return jdbc.queryForObject("""
                insert into protected_area (name,kind,geom,source,source_date)
                values (?,?,ST_Multi(ST_GeomFromText(?,4326)),?,cast(? as date)) returning id
                """, Long.class, name, kind, polygon, source, sourceDate);
    }

    private String rectangle(double west, double east) {
        return "POLYGON((" + west + " 36.99," + east + " 36.99," + east + " 37.01,"
                + west + " 37.01," + west + " 36.99))";
    }

    private String islandsWithHoles(int first, int last) {
        // 타일 안에서 서로 충분히 떨어진 유효한 섬 32개까지 만든다. 시간 제한 대신 실제 ring 보존을 검사한다.
        return jdbc.queryForObject("""
                select ST_AsText(ST_Multi(ST_Collect(
                    ST_Difference(ST_Buffer(center,0.003,32),ST_Buffer(center,0.001,32)) order by n)))
                from (
                    select n, ST_SetSRID(ST_MakePoint(126.99+(n%8)*0.01,37.0+(n/8)*0.01),4326) center
                    from generate_series(?,?) n
                ) islands
                """, String.class, first, last);
    }

    private String originalAreasHash() {
        return jdbc.queryForObject("""
                select md5(coalesce(string_agg(row_to_json(p)::text,'' order by p.id),'')) from protected_area p
                """, String.class);
    }

    private void prepareProtectedDisplay() {
        assertThat(jdbc.queryForObject("select refresh_protected_area_display()", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("""
                select generation=built_generation from protected_area_display_state where singleton
                """, Boolean.class)).isTrue();
    }

    private void region(String code, String name, String fullName, String level) {
        jdbc.update("""
                insert into admin_region (code, name, full_name, level, geom, source)
                values (?, ?, ?, ?, ST_Multi(ST_GeomFromText(?, 4326)), ?)
                """, code, name, fullName, level, POLYGON, "가상 행정경계 출처");
    }

    private String revision() throws Exception {
        return revision(mvc.perform(get("/api/v1/layers")).andExpect(status().isOk()).andReturn());
    }

    private String revision(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.revision");
    }

    private MvcResult tileResponse(String layer) throws Exception {
        return mvc.perform(get(TILE.formatted(layer)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MVT_TYPE))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, cachePolicy(layer)))
                .andReturn();
    }

    private MvtLayer tile(String layer) throws Exception {
        List<MvtLayer> layers = decodeTile(tileResponse(layer).getResponse().getContentAsByteArray());
        assertThat(layers).hasSize(1);
        MvtLayer decoded = layers.get(0);
        assertThat(decoded.name()).isEqualTo(layer);
        assertThat(decoded.version()).isEqualTo(2);
        assertThat(decoded.extent()).isEqualTo(4096);
        assertThat(decoded.features()).isNotEmpty();
        decoded.features().forEach(MapTileIntegrationTest::assertPolygon);
        return decoded;
    }

    private static String cachePolicy(String layer) {
        return layer.equals("protected") ? "no-store" : "no-cache, public";
    }

    private String expiredToken() {
        SecretKey key = new SecretKeySpec(properties.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().subject("1").claim("role", "CORP")
                .id(UUID.randomUUID().toString()).issuedAt(now.minusSeconds(7200)).expiresAt(now.minusSeconds(3600)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private static Path emptyDirectory() {
        try {
            return Files.createTempDirectory("terre-map-tile-test-");
        } catch (IOException e) {
            throw new IllegalStateException("빈 테스트 폴더를 만들 수 없습니다", e);
        }
    }

    private record MvtLayer(String name, int version, int extent, List<MvtFeature> features) {}
    private record MvtFeature(int type, Map<String, Object> properties, List<Long> geometry) {}

    // 테스트에 필요한 MVT layer/feature/tags/geometry만 protobuf wire 형식으로 읽는다.
    private static List<MvtLayer> decodeTile(byte[] bytes) {
        WireReader reader = new WireReader(bytes);
        List<MvtLayer> layers = new ArrayList<>();
        while (reader.hasNext()) {
            int tag = reader.tag();
            if (tag == 26) layers.add(decodeLayer(reader.bytes()));
            else reader.skip(tag);
        }
        return layers;
    }

    private static MvtLayer decodeLayer(byte[] bytes) {
        WireReader reader = new WireReader(bytes);
        String name = null;
        int version = 0;
        int extent = 0;
        List<String> keys = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        List<byte[]> features = new ArrayList<>();
        while (reader.hasNext()) {
            int tag = reader.tag();
            switch (tag) {
                case 10 -> name = new String(reader.bytes(), StandardCharsets.UTF_8);
                case 18 -> features.add(reader.bytes());
                case 26 -> keys.add(new String(reader.bytes(), StandardCharsets.UTF_8));
                case 34 -> values.add(decodeValue(reader.bytes()));
                case 40 -> extent = Math.toIntExact(reader.varint());
                case 120 -> version = Math.toIntExact(reader.varint());
                default -> reader.skip(tag);
            }
        }
        return new MvtLayer(name, version, extent, features.stream().map(feature -> decodeFeature(feature, keys, values)).toList());
    }

    private static MvtFeature decodeFeature(byte[] bytes, List<String> keys, List<Object> values) {
        WireReader reader = new WireReader(bytes);
        int type = 0;
        List<Long> tags = List.of();
        List<Long> geometry = List.of();
        while (reader.hasNext()) {
            int tag = reader.tag();
            switch (tag) {
                case 18 -> tags = packed(reader.bytes());
                case 24 -> type = Math.toIntExact(reader.varint());
                case 34 -> geometry = packed(reader.bytes());
                default -> reader.skip(tag);
            }
        }
        assertThat(tags.size() % 2).isZero();
        Map<String, Object> properties = new LinkedHashMap<>();
        for (int i = 0; i < tags.size(); i += 2) {
            properties.put(keys.get(Math.toIntExact(tags.get(i))), values.get(Math.toIntExact(tags.get(i + 1))));
        }
        return new MvtFeature(type, properties, geometry);
    }

    private static Object decodeValue(byte[] bytes) {
        WireReader reader = new WireReader(bytes);
        int tag = reader.tag();
        return switch (tag) {
            case 10 -> new String(reader.bytes(), StandardCharsets.UTF_8);
            case 32, 40 -> reader.varint();
            case 48 -> zigzag(reader.varint());
            case 56 -> reader.varint() != 0;
            default -> throw new AssertionError("예상하지 않은 MVT 속성 형식: " + tag);
        };
    }

    private static List<Long> packed(byte[] bytes) {
        WireReader reader = new WireReader(bytes);
        List<Long> values = new ArrayList<>();
        while (reader.hasNext()) values.add(reader.varint());
        return values;
    }

    private static void assertPolygon(MvtFeature feature) {
        assertThat(feature.type()).isEqualTo(3);
        List<Long> geometry = feature.geometry();
        List<Integer> commands = new ArrayList<>();
        long x = 0;
        long y = 0;
        for (int i = 0; i < geometry.size();) {
            long command = geometry.get(i++);
            int id = (int) (command & 7);
            int count = Math.toIntExact(command >>> 3);
            commands.add(id);
            assertThat(count).isPositive();
            assertThat(id).isIn(1, 2, 7);
            if (id == 7) {
                assertThat(count).isEqualTo(1);
                continue;
            }
            for (int point = 0; point < count; point++) {
                x += zigzag(geometry.get(i++));
                y += zigzag(geometry.get(i++));
                assertThat(x).isBetween(-64L, 4160L);
                assertThat(y).isBetween(-64L, 4160L);
            }
        }
        assertThat(commands).contains(1, 2, 7);
    }

    private static List<Integer> polygonRingSizes(MvtFeature feature) {
        List<Integer> sizes = new ArrayList<>();
        List<Long> geometry = feature.geometry();
        int points = 0;
        for (int i = 0; i < geometry.size();) {
            long command = geometry.get(i++);
            int id = (int) (command & 7);
            int count = Math.toIntExact(command >>> 3);
            if (id == 7) {
                sizes.add(points);
                points = 0;
            } else {
                points += count;
                i += count * 2;
            }
        }
        assertThat(points).as("모든 다각형 ring이 닫혔는지").isZero();
        return sizes;
    }

    private static List<Long> polygonSignedDoubleAreas(MvtFeature feature) {
        List<Long> areas = new ArrayList<>();
        List<long[]> ring = new ArrayList<>();
        List<Long> geometry = feature.geometry();
        long x = 0;
        long y = 0;
        for (int i = 0; i < geometry.size();) {
            long command = geometry.get(i++);
            int id = (int) (command & 7);
            int count = Math.toIntExact(command >>> 3);
            if (id == 7) {
                long signedArea = 0;
                for (int point = 0; point < ring.size(); point++) {
                    long[] from = ring.get(point);
                    long[] to = ring.get((point + 1) % ring.size());
                    signedArea += from[0] * to[1] - to[0] * from[1];
                }
                areas.add(signedArea);
                ring.clear();
            } else {
                for (int point = 0; point < count; point++) {
                    x += zigzag(geometry.get(i++));
                    y += zigzag(geometry.get(i++));
                    ring.add(new long[] {x, y});
                }
            }
        }
        assertThat(ring).isEmpty();
        return areas;
    }

    private static long zigzag(long value) {
        return (value >>> 1) ^ -(value & 1);
    }

    private static final class WireReader {
        private final byte[] data;
        private int position;

        private WireReader(byte[] data) {
            this.data = data;
        }

        private boolean hasNext() {
            return position < data.length;
        }

        private int tag() {
            return Math.toIntExact(varint());
        }

        private long varint() {
            long value = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                assertThat(position).as("protobuf 값의 범위").isLessThan(data.length);
                int next = data[position++] & 0xff;
                value |= (long) (next & 0x7f) << shift;
                if ((next & 0x80) == 0) return value;
            }
            throw new AssertionError("MVT varint가 너무 깁니다");
        }

        private byte[] bytes() {
            int size = Math.toIntExact(varint());
            assertThat(size).isBetween(0, data.length - position);
            byte[] result = Arrays.copyOfRange(data, position, position + size);
            position += size;
            return result;
        }

        private void skip(int tag) {
            switch (tag & 7) {
                case 0 -> varint();
                case 1 -> position += 8;
                case 2 -> bytes();
                case 5 -> position += 4;
                default -> throw new AssertionError("지원하지 않는 protobuf wire 형식: " + tag);
            }
            assertThat(position).isLessThanOrEqualTo(data.length);
        }
    }
}
