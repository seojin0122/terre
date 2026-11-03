package kr.terre.domain.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.domain.region.model.RegionElevation;
import kr.terre.domain.region.model.RegionElevationRepository;
import kr.terre.global.security.config.SecurityConfig;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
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

/** 합성 PNG와 전용 PostGIS DB의 임시 스키마로 실제 HTTP 응답을 확인한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DemTileIntegrationTest {

    private static final String SCHEMA = "dem_tile_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Path TEST_DIR = temporaryDirectory();
    private static final Path DEM_DIR = directory("dem");
    private static final Path COMPANY_DIR = directory("company");
    private static final String JWT_SECRET = "dem-http-integration-test-secret-at-least-32-bytes";
    private static final String DATA_TILE = "/api/v1/tiles/dem/8/218/99.png";
    private static final String MISSING_TILE = "/api/v1/tiles/dem/8/219/99.png";
    private static final String CORRUPT_TILE = "/api/v1/tiles/dem/8/220/99.png";
    private static final String SOURCE = "가상 DEM 통계 출처";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build();

    @Value("${local.server.port}")
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    RegionElevationRepository elevations;

    // 공개 DEM 요청은 실제 인증 필터를 거치되 로그인 저장소에 접근하지 않아야 한다.
    @MockitoBean
    TokenStore tokenStore;

    private byte[] dataPng;

    @DynamicPropertySource
    static void isolatedDatabaseAndFiles(DynamicPropertyRegistry registry) {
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
        registry.add("terre.dem-dir", DEM_DIR::toString);
        registry.add("terre.company-dir", COMPANY_DIR::toString);
        registry.add("terre.jwt-secret", () -> JWT_SECRET);
    }

    @BeforeEach
    void 격리_스키마를_확인하고_합성_PNG를_준비한다() throws IOException {
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 256; y++) {
            for (int x = 0; x < 256; x++) {
                image.setRGB(x, y, (128 << 16) | (y << 8) | x);
            }
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, "png", output)).isTrue();
        dataPng = output.toByteArray();
        Path path = DEM_DIR.resolve("8/218/99.png");
        Files.createDirectories(path.getParent());
        Files.write(path, dataPng);
    }

    @AfterAll
    void 임시_스키마와_테스트_폴더를_지운다() throws IOException {
        try {
            // 직접 만든 UUID 스키마만 지우며 public의 테이블은 건드리지 않는다.
            jdbc.execute("drop schema " + SCHEMA + " cascade");
        } finally {
            try (var paths = Files.walk(TEST_DIR)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    if (!path.toAbsolutePath().normalize().startsWith(TEST_DIR)) {
                        throw new IOException("테스트 폴더 밖은 지울 수 없습니다");
                    }
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    @Test
    void 실제_PNG_바이트와_256칸_크기와_자료_캐시_헤더를_보낸다() throws Exception {
        HttpResponse<byte[]> response = request("GET", DATA_TILE, null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.version()).isEqualTo(HttpClient.Version.HTTP_1_1);
        assertPngHeaders(response, "no-cache, public", "data");
        assertThat(response.body()).containsExactly(dataPng);
        BufferedImage image = image(response);
        assertThat(image.getWidth()).isEqualTo(256);
        assertThat(image.getHeight()).isEqualTo(256);
        verifyNoInteractions(tokenStore);
    }

    @Test
    void 실제_HTTP_재검증은_같은_PNG만_304이고_파일_교체와_삭제를_반영한다() throws Exception {
        HttpResponse<byte[]> first = request("GET", DATA_TILE, null);
        String etag = first.headers().firstValue("ETag").orElseThrow();
        HttpRequest conditional = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + DATA_TILE))
                .timeout(Duration.ofSeconds(10)).header("If-None-Match", etag).GET().build();
        HttpResponse<byte[]> same = HTTP.send(conditional, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(same.statusCode()).isEqualTo(304);
        assertThat(same.body()).isEmpty();
        assertThat(same.headers().firstValue("Cache-Control")).contains("no-cache, public");
        assertThat(same.headers().firstValue("X-Terre-DEM")).contains("data");

        BufferedImage image = ImageIO.read(new ByteArrayInputStream(dataPng));
        image.setRGB(0, 0, 0xff123456);
        Path file = DEM_DIR.resolve("8/218/99.png");
        assertThat(ImageIO.write(image, "png", file.toFile())).isTrue();
        byte[] changedBytes = Files.readAllBytes(file);
        HttpResponse<byte[]> changed = HTTP.send(conditional, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(changed.statusCode()).isEqualTo(200);
        assertThat(changed.body()).containsExactly(changedBytes);
        assertThat(changed.headers().firstValue("ETag").orElseThrow()).isNotEqualTo(etag);

        Files.delete(file);
        HttpResponse<byte[]> missing = HTTP.send(conditional, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(missing.statusCode()).isEqualTo(200);
        assertPngHeaders(missing, "no-store", "missing");
        assertThat(missing.headers().firstValue("ETag")).isEmpty();
    }

    @Test
    void 없는_타일은_모든_픽셀이_0m인_PNG와_누락_헤더를_보낸다() throws Exception {
        HttpResponse<byte[]> response = request("GET", MISSING_TILE, null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertPngHeaders(response, "no-store", "missing");
        BufferedImage image = image(response);
        assertThat(image.getWidth()).isEqualTo(256);
        assertThat(image.getHeight()).isEqualTo(256);
        assertThat(image.getRGB(0, 0, 256, 256, null, 0, 256)).containsOnly(0xff800000);
        verifyNoInteractions(tokenStore);
    }

    @Test
    void 문자와_정수_초과와_좌표_범위_오류는_404를_보낸다() throws Exception {
        for (String coords : List.of("not-a-number/0/0", "8/not-a-number/0", "8/0/not-a-number",
                "2147483648/0/0", "8/2147483648/0", "8/0/2147483648", "99999999999999999999/0/0",
                "-1/0/0", "13/0/0", "8/-1/0", "8/256/0", "8/0/-1", "8/0/256")) {
            HttpResponse<byte[]> response = request("GET", "/api/v1/tiles/dem/" + coords + ".png", null);

            assertThat(response.statusCode()).as(coords).isEqualTo(404);
            assertThat(JsonPath.<String>read(text(response), "$.code")).as(coords).isEqualTo("MAP_TILE_NOT_FOUND");
        }
        verifyNoInteractions(tokenStore);
    }

    @Test
    void 만료_서명과_불용_쿠키는_공개_GET만_통과하고_나머지_경로는_인증을_요구한다() throws Exception {
        List<String> cookies = List.of("not-a-jwt", expiredToken());
        for (String cookie : cookies) {
            assertThat(request("GET", DATA_TILE, cookie).statusCode()).isEqualTo(200);
            assertThat(request("GET", MISSING_TILE, cookie).statusCode()).isEqualTo(200);
        }
        verifyNoInteractions(tokenStore);

        for (String cookie : cookies) {
            assertThat(request("GET", "/api/v1/me", cookie).statusCode()).isEqualTo(401);
            assertThat(request("POST", DATA_TILE, cookie).statusCode()).isEqualTo(401);
            assertThat(request("GET", "/api/v1/admin/users", cookie).statusCode()).isEqualTo(401);
            for (String path : List.of(DATA_TILE + ".json", DATA_TILE + "/extra",
                    "/api/v1/tiles/dem/8/218/99.jpg", "/api/v1/tiles/dem/8/218/99.PNG")) {
                assertThat(request("GET", path, cookie).statusCode()).as(path).isEqualTo(401);
            }
        }
        assertThat(request("GET", "/api/v1/me", null).statusCode()).isEqualTo(401);
        assertThat(request("POST", DATA_TILE, null).statusCode()).isEqualTo(401);
        assertThat(request("GET", "/api/v1/admin/users", null).statusCode()).isEqualTo(401);
    }

    @Test
    void 손상_PNG는_경로와_내부_예외를_숨긴_고정_503_응답을_보낸다() throws Exception {
        Path path = DEM_DIR.resolve("8/220/99.png");
        Files.createDirectories(path.getParent());
        Files.writeString(path, "not-a-png", StandardCharsets.UTF_8);

        HttpResponse<byte[]> response = request("GET", CORRUPT_TILE, null);

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Cache-Control"))
                .contains("no-cache, no-store, max-age=0, must-revalidate");
        assertThat(response.headers().firstValue("ETag")).isEmpty();
        Map<String, Object> error = JsonPath.read(text(response), "$");
        assertThat(error).containsOnlyKeys("code", "message")
                .containsEntry("code", "SERVICE_UNAVAILABLE")
                .containsEntry("message", "잠시 뒤에 다시 시도해 주세요.");
        assertThat(text(response)).doesNotContain(TEST_DIR.toString(), TEST_DIR.getFileName().toString(),
                "FileElevationSource", "IOException");
        verifyNoInteractions(tokenStore);
    }

    @Test
    void 지역_조회_포트가_격리_DB의_0과_음수와_null과_칸_수를_보존하고_없는_행을_생략한다() {
        elevation("DEM_ZERO", "0.0", "0.0", "0.0", 7);
        elevation("DEM_NEGATIVE", "-12.5", "12.5", "0.0", 11);
        elevation("DEM_EMPTY", null, null, null, 0);

        assertThat(elevations.findByRegionCodes(List.of("DEM_ZERO", "DEM_NEGATIVE", "DEM_EMPTY",
                "DEM_MISSING", "DEM_NEGATIVE"))).containsExactlyInAnyOrder(
                new RegionElevation("DEM_ZERO", new BigDecimal("0.0"), new BigDecimal("0.0"), new BigDecimal("0.0"), 7, SOURCE),
                new RegionElevation("DEM_NEGATIVE", new BigDecimal("-12.5"), new BigDecimal("12.5"), new BigDecimal("0.0"), 11, SOURCE),
                new RegionElevation("DEM_EMPTY", null, null, null, 0, SOURCE));
    }

    private HttpResponse<byte[]> request(String method, String path, String cookie) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10)).method(method, HttpRequest.BodyPublishers.noBody());
        if (cookie != null) {
            request.header("Cookie", SecurityConfig.TOKEN_COOKIE + "=" + cookie);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static void assertPngHeaders(HttpResponse<byte[]> response, String cache, String presence) {
        assertThat(response.headers().firstValue("Content-Type")).contains("image/png");
        assertThat(response.headers().firstValue("Cache-Control")).contains(cache);
        assertThat(response.headers().firstValue("X-Terre-DEM")).contains(presence);
    }

    private static BufferedImage image(HttpResponse<byte[]> response) throws IOException {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(response.body()));
        assertThat(image).isNotNull();
        return image;
    }

    private static String text(HttpResponse<byte[]> response) {
        return new String(response.body(), StandardCharsets.UTF_8);
    }

    private static String expiredToken() {
        var key = new SecretKeySpec(JWT_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().subject("1").claim("role", "CORP")
                .id(UUID.randomUUID().toString()).issuedAt(now.minusSeconds(7200)).expiresAt(now.minusSeconds(3600)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private void elevation(String code, String min, String max, String mean, int cells) {
        jdbc.update("""
                insert into admin_region (code, name, full_name, level, geom, source)
                values (?, ?, ?, 'EMD', ST_Multi(ST_GeomFromText(?, 4326)), ?)
                """, code, "가상 읍면동", "가상도 가상시 가상동",
                "POLYGON((127 37,127.01 37,127.01 37.01,127 37.01,127 37))", "가상 경계 출처");
        jdbc.update("""
                insert into region_elevation (region_code, min_m, max_m, mean_m, cells, source)
                values (?, ?, ?, ?, ?, ?)
                """, code, decimal(min), decimal(max), decimal(mean), cells, SOURCE);
    }

    private static BigDecimal decimal(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static Path temporaryDirectory() {
        try {
            return Files.createTempDirectory("terre-dem-http-test-").toAbsolutePath().normalize();
        } catch (IOException e) {
            throw new IllegalStateException("테스트 폴더를 만들 수 없습니다", e);
        }
    }

    private static Path directory(String name) {
        try {
            return Files.createDirectory(TEST_DIR.resolve(name));
        } catch (IOException e) {
            throw new IllegalStateException("테스트 하위 폴더를 만들 수 없습니다", e);
        }
    }
}
