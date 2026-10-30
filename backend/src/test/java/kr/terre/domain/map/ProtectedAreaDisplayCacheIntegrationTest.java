package kr.terre.domain.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.terre.domain.member.model.TokenStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 정확한 표시 도형의 준비·무효화·실패 복구를 전용 DB의 가상 자료로 확인한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProtectedAreaDisplayCacheIntegrationTest {

    private static final String SCHEMA = "display_cache_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Path COMPANY_DIR = emptyDirectory();
    private static final String KIND = "CACHE_TEST_PUBLIC";
    private static final String TILE = "/api/v1/tiles/protected/10/873/398.mvt";
    private static final String POLYGON = "POLYGON((126.99 36.99,127.01 36.99,127.01 37.01,126.99 37.01,126.99 36.99))";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoBean TokenStore tokenStore;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://[^/]+/terre_tiles_test(?:\\?.*)?")) {
            throw new IllegalStateException("terre_tiles_test 전용 PostGIS DB를 지정해 주세요");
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
    void 공개_원본_하나와_준비된_표시_도형을_만든다() {
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        jdbc.update("delete from protected_area");
        jdbc.update("delete from protected_kind");
        jdbc.update("""
                insert into protected_kind(code,name,is_public,default_on)
                values (?, ?, true, true)
                """, KIND, "가상 공개 종류");
        area("first", POLYGON);
        refresh();
        assertThat(cacheCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select ST_SRID(geom) from protected_area", Integer.class)).isEqualTo(4326);
        assertThat(jdbc.queryForObject("select ST_SRID(geom) from protected_area_display_cache", Integer.class)).isEqualTo(3857);
    }

    @AfterAll
    void 전용_스키마와_빈_회사_폴더만_정리한다() throws IOException {
        jdbc.execute("drop schema " + SCHEMA + " cascade");
        Files.deleteIfExists(COMPANY_DIR);
    }

    @Test
    void 원본_추가_수정_삭제는_준비_전에도_즉시_API에_반영되고_재준비_결과와_일치한다() throws Exception {
        byte[] first = tile();
        assertThat(first).isNotEmpty();
        long originalGeneration = state().generation();

        long second = area("second", "POLYGON((127.02 37,127.03 37,127.03 37.01,127.02 37.01,127.02 37))");
        assertDirty();
        assertThat(state().generation()).isGreaterThan(originalGeneration);
        assertThat(cacheCount()).as("새 원본이 아직 준비 표에는 없음").isEqualTo(1);
        byte[] inserted = tile();
        assertThat(inserted).isNotEqualTo(first);
        refresh();
        assertThat(cacheCount()).isEqualTo(2);
        assertThat(tile()).isEqualTo(inserted);

        jdbc.update("update protected_area set geom=ST_Translate(geom,-2,0) where id=?", second);
        assertDirty();
        assertThat(tile()).as("옛 준비 도형 대신 이동한 원본을 읽음").isEqualTo(first);
        refresh();
        assertThat(tile()).isEqualTo(first);

        jdbc.update("delete from protected_area where name=?", "first");
        assertDirty();
        assertThat(tile()).as("남은 원본은 타일 밖에 있음").isEmpty();
        refresh();
        assertThat(cacheCount()).isEqualTo(1);
        assertThat(tile()).isEmpty();
    }

    @Test
    void 원본_TRUNCATE는_옛_준비_도형을_노출하지_않고_빈_준비_상태도_유효하다() throws Exception {
        assertThat(tile()).isNotEmpty();
        jdbc.execute("truncate protected_area");
        assertDirty();
        assertThat(cacheCount()).as("준비 표는 아직 이전 행을 보관").isEqualTo(1);
        assertThat(tile()).isEmpty();

        refresh();
        assertReady();
        assertThat(cacheCount()).isZero();
        assertThat(tile()).isEmpty();
    }

    @Test
    void 공개_여부_변경은_재준비를_기다리지_않고_숨김과_복원을_반영한다() throws Exception {
        byte[] publicTile = tile();
        jdbc.update("update protected_kind set is_public=false where code=?", KIND);
        assertDirty();
        assertThat(cacheCount()).isEqualTo(1);
        assertThat(tile()).as("공개 해제 직후 비공개 도형 비노출").isEmpty();
        refresh();
        assertThat(cacheCount()).isZero();

        jdbc.update("update protected_kind set is_public=true where code=?", KIND);
        assertDirty();
        assertThat(tile()).as("빈 준비 표 대신 다시 공개된 원본을 읽음").isEqualTo(publicTile);
        refresh();
        assertThat(cacheCount()).isEqualTo(1);
        assertThat(tile()).isEqualTo(publicTile);
    }

    @Test
    void 종류의_이름과_색_변경은_도형_세대를_유지하면서_현재_표시에_반영한다() throws Exception {
        State before = state();
        String prepared = cacheHash();
        byte[] beforeTile = tile();

        jdbc.update("update protected_kind set name=?,color=? where code=?", "updated-kind-name", "#abcdef", KIND);

        assertThat(state()).isEqualTo(before);
        assertThat(cacheHash()).isEqualTo(prepared);
        mvc.perform(get("/api/v1/layers")).andExpect(status().isOk())
                .andExpect(jsonPath("$.layers[0].name").value("updated-kind-name"))
                .andExpect(jsonPath("$.layers[0].color").value("#abcdef"));
        byte[] afterTile = tile();
        assertThat(afterTile).isNotEqualTo(beforeTile);
        assertThat(new String(afterTile, StandardCharsets.UTF_8)).contains("updated-kind-name");
    }

    @Test
    void 같은_세대의_반복_준비는_원본과_준비_행을_다시_쓰지_않는다() throws Exception {
        State before = state();
        String original = originalHash();
        String prepared = cacheHash();
        String tupleVersions = cacheTupleVersions();
        byte[] bytes = tile();

        refresh();
        refresh();

        assertThat(state()).isEqualTo(before);
        assertThat(originalHash()).isEqualTo(original);
        assertThat(cacheHash()).isEqualTo(prepared);
        assertThat(cacheTupleVersions()).as("DELETE/INSERT 없이 준비 행의 xmin 보존").isEqualTo(tupleVersions);
        assertThat(tile()).isEqualTo(bytes);
    }

    @Test
    void 원본_트랜잭션이_롤백되면_무효화_세대도_함께_복원된다() throws Exception {
        State before = state();
        String original = originalHash();
        String prepared = cacheHash();
        byte[] bytes = tile();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("update protected_area set name=?", "rolled-back");
            assertDirty();
            assertThat(state().generation()).isGreaterThan(before.generation());
            status.setRollbackOnly();
        });

        assertThat(state()).isEqualTo(before);
        assertReady();
        assertThat(originalHash()).isEqualTo(original);
        assertThat(cacheHash()).isEqualTo(prepared);
        assertThat(tile()).isEqualTo(bytes);
    }

    @Test
    void 재준비_중_투영이_실패하면_이전_준비_행과_완료_세대를_보존한다() throws Exception {
        State before = state();
        String prepared = cacheHash();
        String tupleVersions = cacheTupleVersions();
        byte[] bytes = tile();
        // 평면 다각형 자체는 유효하지만 위도 범위를 벗어나므로 Web Mercator 투영은 실패한다.
        long invalid = area("invalid-projection", "POLYGON((127 95,127.01 95,127.01 95.01,127 95.01,127 95))");
        State dirty = state();
        assertDirty();

        assertThatThrownBy(this::refresh).isInstanceOf(DataAccessException.class);

        assertThat(state()).isEqualTo(dirty);
        assertThat(state().builtGeneration()).isEqualTo(before.builtGeneration());
        assertThat(cacheHash()).isEqualTo(prepared);
        assertThat(cacheTupleVersions()).as("실패한 DELETE/INSERT가 롤백됨").isEqualTo(tupleVersions);
        assertThat(tile()).as("잘못된 원본은 타일 밖이고 정상 원본의 fallback 조회는 가능").isEqualTo(bytes);
        jdbc.update("delete from protected_area where id=?", invalid);
        refresh();
        assertReady();
        assertThat(cacheHash()).isEqualTo(prepared);
        assertThat(tile()).isEqualTo(bytes);
    }

    @Test
    void 준비_함수는_호출자의_search_path가_달라도_생성된_스키마를_사용한다() {
        area("second", "POLYGON((127.02 37,127.03 37,127.03 37.01,127.02 37.01,127.02 37))");
        assertDirty();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.execute("set local search_path=public");
            // UUID로 만든 이 테스트 스키마만 명시하며 public의 업무 표에는 접근하지 않는다.
            assertThat(jdbc.queryForObject("select " + SCHEMA + ".refresh_protected_area_display()", Boolean.class)).isTrue();
        });

        assertReady();
        assertThat(cacheCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
    }

    @Test
    void 원본_잠금으로_준비가_거절돼도_그_트랜잭션은_세대_행_잠금을_남기지_않는다() throws Exception {
        for (String table : List.of("protected_area", "protected_kind")) {
            jdbc.update("update protected_area set name=name");
            assertDirty();
            State before = state();
            String prepared = cacheHash();
            try (Connection blocker = jdbc.getDataSource().getConnection();
                 Connection refresher = jdbc.getDataSource().getConnection();
                 Connection probe = jdbc.getDataSource().getConnection()) {
                beginBounded(blocker);
                beginBounded(refresher);
                beginBounded(probe);
                try {
                    // 표 이름은 이 고정 목록뿐이다. 해당 테스트 스키마 밖의 잠금은 잡지 않는다.
                    try (Statement statement = blocker.createStatement()) {
                        statement.execute("lock table " + SCHEMA + "." + table + " in access exclusive mode");
                    }
                    try (Statement statement = refresher.createStatement();
                         ResultSet result = statement.executeQuery("select refresh_protected_area_display()")) {
                        assertThat(result.next()).isTrue();
                        assertThat(result.getBoolean(1)).as(table + " 잠금 중에는 준비를 기다리지 않음").isFalse();
                    }
                    // refresher의 바깥 트랜잭션은 아직 열려 있다. 예외 하위 트랜잭션의 행 잠금만 풀려야 한다.
                    try (Statement statement = probe.createStatement();
                         ResultSet result = statement.executeQuery("""
                                 select generation from protected_area_display_state where singleton for update nowait
                                 """)) {
                        assertThat(result.next()).isTrue();
                        assertThat(result.getLong(1)).isEqualTo(before.generation());
                    }
                } finally {
                    probe.rollback();
                    refresher.rollback();
                    blocker.rollback();
                }
            }
            assertThat(state()).isEqualTo(before);
            assertThat(cacheHash()).isEqualTo(prepared);
            refresh();
        }
    }

    @Test
    void 두_원본_작성자는_세대부터_잠가_서로_다른_행_수정에서도_교착하지_않는다() throws Exception {
        long first = jdbc.queryForObject("select id from protected_area where name=?", Long.class, "first");
        long second = area("second", "POLYGON((127.02 37,127.03 37,127.03 37.01,127.02 37.01,127.02 37))");
        refresh();
        State before = state();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<Integer> waitingWriter = null;
        try (Connection writer1 = jdbc.getDataSource().getConnection();
             Connection writer2 = jdbc.getDataSource().getConnection()) {
            beginBounded(writer1);
            beginBounded(writer2);
            int writer2Pid;
            try (Statement statement = writer2.createStatement(); ResultSet result = statement.executeQuery("select pg_backend_pid()")) {
                assertThat(result.next()).isTrue();
                writer2Pid = result.getInt(1);
            }
            try {
                assertThat(rename(writer1, first, "writer1-first")).isEqualTo(1);
                CountDownLatch entered = new CountDownLatch(1);
                waitingWriter = executor.submit(() -> {
                    entered.countDown();
                    int changed = rename(writer2, second, "writer2-second");
                    writer2.commit();
                    return changed;
                });
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                awaitLockWait(writer2Pid);

                // AFTER 트리거라면 writer2가 second를 먼저 잠근 뒤 세대를 기다려 이 문장이 교착한다.
                assertThat(rename(writer1, second, "writer1-second")).isEqualTo(1);
                writer1.commit();
                assertThat(waitingWriter.get(10, TimeUnit.SECONDS)).isEqualTo(1);
            } finally {
                // 실패해도 먼저 writer1의 세대를 풀어 기다리던 시험 연결을 종료할 수 있게 한다.
                writer1.rollback();
                if (waitingWriter != null && !waitingWriter.isDone()) {
                    try {
                        waitingWriter.get(10, TimeUnit.SECONDS);
                    } catch (Exception ignored) {
                        waitingWriter.cancel(true);
                    }
                }
                executor.shutdownNow();
                assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
                writer2.rollback();
            }
        } finally {
            executor.shutdownNow();
        }

        assertDirty();
        assertThat(state().generation()).isEqualTo(before.generation() + 3);
        assertThat(jdbc.queryForObject("select name from protected_area where id=?", String.class, first)).isEqualTo("writer1-first");
        assertThat(jdbc.queryForObject("select name from protected_area where id=?", String.class, second)).isEqualTo("writer2-second");
        refresh();
        assertThat(cacheCount()).isEqualTo(2);
    }

    @Test
    void 원본_TRUNCATE는_표_잠금과_세대_잠금의_역순_경합에서_기다리지_않고_롤백한다() throws Exception {
        long first = jdbc.queryForObject("select id from protected_area where name=?", Long.class, "first");
        State before = state();
        String original = originalHash();
        String prepared = cacheHash();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<String> truncater = null;
        try (Connection writer = jdbc.getDataSource().getConnection();
             Connection truncateConnection = jdbc.getDataSource().getConnection()) {
            beginBounded(writer);
            beginBounded(truncateConnection);
            int truncatePid;
            try (Statement statement = truncateConnection.createStatement();
                 ResultSet result = statement.executeQuery("select pg_backend_pid()")) {
                assertThat(result.next()).isTrue();
                truncatePid = result.getInt(1);
            }
            try {
                // 종류 작성자는 세대만 잡고, 아직 보호지역 표에는 접근하지 않는다.
                try (PreparedStatement statement = writer.prepareStatement("update protected_kind set is_public=false where code=?")) {
                    statement.setString(1, KIND);
                    assertThat(statement.executeUpdate()).isEqualTo(1);
                }
                CountDownLatch entered = new CountDownLatch(1);
                truncater = executor.submit(() -> {
                    entered.countDown();
                    try (Statement statement = truncateConnection.createStatement()) {
                        statement.execute("truncate protected_area");
                        truncateConnection.commit();
                        return "COMMITTED";
                    } catch (SQLException e) {
                        truncateConnection.rollback();
                        return e.getSQLState();
                    }
                });
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                awaitFinishedOrLockWait(truncater, truncatePid);

                // TRUNCATE가 표 잠금을 가진 채 세대를 기다리면 이 원본 수정과 교착한다.
                assertThat(rename(writer, first, "writer-after-truncate")).isEqualTo(1);
                assertThat(truncater.get(10, TimeUnit.SECONDS)).as("NOWAIT 경합이며 deadlock/부분 커밋이 아님")
                        .isEqualTo("55P03");
            } finally {
                writer.rollback();
                if (truncater != null && !truncater.isDone()) {
                    try {
                        truncater.get(10, TimeUnit.SECONDS);
                    } catch (Exception ignored) {
                        truncater.cancel(true);
                    }
                }
                executor.shutdownNow();
                assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
                truncateConnection.rollback();
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(state()).isEqualTo(before);
        assertReady();
        assertThat(originalHash()).isEqualTo(original);
        assertThat(cacheHash()).isEqualTo(prepared);
        assertThat(tile()).isNotEmpty();
    }

    private long area(String name, String polygon) {
        return jdbc.queryForObject("""
                insert into protected_area(name,kind,geom,source,source_date)
                values (?, ?, ST_Multi(ST_GeomFromText(?,4326)), ?, date '2026-01-01') returning id
                """, Long.class, name, KIND, polygon, "가상 원본 출처");
    }

    private byte[] tile() throws Exception {
        return mvc.perform(get(TILE)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn().getResponse().getContentAsByteArray();
    }

    private State state() {
        return jdbc.queryForObject("""
                select generation,built_generation from protected_area_display_state where singleton
                """, (rs, row) -> new State(rs.getLong("generation"), (Long) rs.getObject("built_generation")));
    }

    private void assertDirty() {
        State current = state();
        assertThat(current.builtGeneration()).isNotNull();
        assertThat(current.generation()).isGreaterThan(current.builtGeneration());
    }

    private void assertReady() {
        State current = state();
        assertThat(current.builtGeneration()).isEqualTo(current.generation());
    }

    private void refresh() {
        assertThat(jdbc.queryForObject("select refresh_protected_area_display()", Boolean.class)).isTrue();
        assertReady();
    }

    private int cacheCount() {
        return jdbc.queryForObject("select count(*) from protected_area_display_cache", Integer.class);
    }

    private String originalHash() {
        return jdbc.queryForObject("""
                select md5(coalesce(string_agg(row_to_json(p)::text,'' order by p.id),'')) from protected_area p
                """, String.class);
    }

    private String cacheHash() {
        return jdbc.queryForObject("""
                select md5(coalesce(string_agg(row_to_json(p)::text,'' order by p.id),'')) from protected_area_display_cache p
                """, String.class);
    }

    private String cacheTupleVersions() {
        return jdbc.queryForObject("""
                select string_agg(id::text||':'||xmin::text,',' order by id) from protected_area_display_cache
                """, String.class);
    }

    private void beginBounded(Connection connection) throws SQLException {
        assertThat(connection.getSchema()).isEqualTo(SCHEMA);
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            statement.execute("set local lock_timeout='10s'");
            statement.execute("set local statement_timeout='15s'");
        }
    }

    private int rename(Connection connection, long id, String name) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("update protected_area set name=? where id=?")) {
            statement.setString(1, name);
            statement.setLong(2, id);
            return statement.executeUpdate();
        }
    }

    private void awaitLockWait(int pid) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            Boolean waiting = jdbc.queryForObject("select wait_event_type='Lock' from pg_stat_activity where pid=?", Boolean.class, pid);
            if (Boolean.TRUE.equals(waiting)) return;
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("두 번째 작성자가 실제 DB 잠금을 기다리는 상태에 도달하지 않았습니다");
    }

    private void awaitFinishedOrLockWait(Future<?> operation, int pid) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            if (operation.isDone()) return;
            Boolean waiting = jdbc.queryForObject("select wait_event_type='Lock' from pg_stat_activity where pid=?", Boolean.class, pid);
            if (Boolean.TRUE.equals(waiting)) return;
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("TRUNCATE가 완료하거나 실제 DB 잠금을 기다리는 상태에 도달하지 않았습니다");
    }

    private static Path emptyDirectory() {
        try {
            return Files.createTempDirectory("terre-display-cache-test-");
        } catch (IOException e) {
            throw new IllegalStateException("빈 테스트 폴더를 만들 수 없습니다", e);
        }
    }

    private record State(long generation, Long builtGeneration) {}
}
