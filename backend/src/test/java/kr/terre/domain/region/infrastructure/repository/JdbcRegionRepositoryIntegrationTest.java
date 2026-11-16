package kr.terre.domain.region.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import kr.terre.domain.region.model.ProtectedSummary;
import kr.terre.domain.region.model.RegionRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * 지역 요약의 보호지역 목록·합계(S15P31C107-165)를 전용 PostGIS DB 의 임시 스키마와 가상 도형으로 검증한다.
 *
 * <p>가상 자료를 넣은 뒤 적재기처럼 {@code refresh_protected_area_display()} 를 불러 읍면동별 값을 미리 계산해 둔다.
 * 그래서 기본은 미리 계산한 값을 더하는 길이고, 원래 계산(공간 교차)은 자료를 바꿔 미리 계산을 낡게 만든 테스트에서 본다.
 *
 * <p>가상 도형(경도 127.0~127.4, 위도 37.0~37.1 의 직사각형)
 * <pre>
 *   지역 A(읍면동) 127.00~127.10   지역 B(읍면동) 127.10~127.20   지역 S(시군구) = A ∪ B   지역 C(읍면동) 127.30~127.40
 *   지역 D(읍면동) 126.90~126.95 — p6 의 서쪽 경계에만 닿는다     지역 S2(시군구) = C ∪ D
 *   p0 가상 습지 조각 — 선택 지역 밖. 같은 그룹의 대표 ID(가장 작은 번호)·기준일(가장 늦은 날)을 정한다
 *   p1 가상 공원 조각 — A 안           p2 가상 공원 조각 — B 안 (p1 과 같은 그룹)
 *   p3 가상 습지 조각 — A 안, p1 과 일부 겹침(다른 그룹끼리의 겹침)
 *   p4 3km 참고 영역 — A 안. 목록에는 나오고 합계에서는 빠진다
 *   p5 비공개 보호지역 — A 안. 목록·합계 모두 제외
 *   p6 공개 보호지역 — A 의 서쪽 경계에 닿기만 함. 교차 면적이 0 이라 제외
 * </pre>
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Import(JdbcRegionRepositoryIntegrationTest.SqlRecorderConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class JdbcRegionRepositoryIntegrationTest {

    private static final String SCHEMA = "region_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Path COMPANY_DIR = emptyDirectory();
    /** DB 로 실제로 보낸 SQL 문장. 저장소 한 번 호출이 DB 를 몇 번 다녀오는지 센다. */
    private static final List<String> SENT_SQL = new CopyOnWriteArrayList<>();

    private static final String A = "9990101";
    private static final String B = "9990102";
    private static final String S = "99901";
    private static final String C = "9990201";
    private static final String D = "9990202";
    private static final String S2 = "99902";

    private static final String REGION_A = rect(127.00, 37.00, 127.10, 37.10);
    private static final String REGION_B = rect(127.10, 37.00, 127.20, 37.10);
    /** 적재기처럼 A, B 를 합친 모양이라 맞닿는 127.10 에도 꼭짓점이 있다(지구 곡면 면적이 A + B 와 같다). */
    private static final String REGION_S =
            "POLYGON((127 37,127.1 37,127.2 37,127.2 37.1,127.1 37.1,127 37.1,127 37))";
    private static final String REGION_C = rect(127.30, 37.00, 127.40, 37.10);
    private static final String REGION_D = rect(126.90, 37.00, 126.95, 37.10);
    private static final String REGION_S2 = multi(REGION_C, REGION_D);

    private static final String P0_FAR_WETLAND = rect(127.50, 37.50, 127.51, 37.51);
    private static final String P1_PARK_IN_A = rect(127.02, 37.02, 127.06, 37.06);
    private static final String P2_PARK_IN_B = rect(127.12, 37.02, 127.14, 37.04);
    private static final String P3_WETLAND_IN_A = rect(127.04, 37.04, 127.09, 37.07);
    private static final String P4_BUFFER_IN_A = rect(127.00, 37.00, 127.01, 37.01);
    private static final String P5_PRIVATE_IN_A = rect(127.03, 37.07, 127.05, 37.09);
    private static final String P6_TOUCHING_A = rect(126.95, 37.00, 127.00, 37.10);

    @Autowired JdbcTemplate jdbc;
    @Autowired RegionRepository regions;

    private long p0;
    private long p1;
    private long p4;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        // 1) 전용 테스트 DB 주소가 아니면 실제 자료를 건드리지 않도록 시작을 중단한다.
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches("jdbc:postgresql://[^/]+/terre_(regions|tiles)_test(?:\\?.*)?")) {
            throw new IllegalStateException("전용 PostGIS 테스트 DB를 지정해 주세요");
        }
        // 2) 이번 테스트만의 스키마에 Flyway 로 표를 만들고, JDBC 연결은 그 스키마를 먼저 본다.
        registry.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        registry.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", ""));
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        // 3) 외부 회사 자료 대신 비어 있는 임시 디렉터리만 보게 한다.
        registry.add("terre.company-dir", COMPANY_DIR::toString);
        registry.add("terre.admin-password", () -> "");
    }

    @BeforeAll
    void 가상_행정구역과_보호지역을_넣는다() {
        region(A, "가상 A동", "EMD", S, REGION_A);
        region(B, "가상 B동", "EMD", S, REGION_B);
        region(S, "가상 시군", "SGG", null, REGION_S);
        region(C, "가상 C동", "EMD", S2, REGION_C);
        region(D, "가상 D동", "EMD", S2, REGION_D);
        region(S2, "가상 시군2", "SGG", null, REGION_S2);

        kind("TEST_PARK", "가상 공원 종류", true);
        kind("TEST_WETLAND", "가상 습지 종류", true);
        kind("TEST_PRIVATE", "가상 비공개 종류", false);
        kind("NATIONAL_PARK_3KM", "국립공원 3km", true);

        // 번호 순서가 대표 ID 를 정하므로 넣는 순서를 지킨다(p0 이 습지 그룹의 대표).
        p0 = area("TEST_WETLAND", "가상 습지", "출처-습지", "2026-01-01", P0_FAR_WETLAND);
        p1 = area("TEST_PARK", "가상 공원", "출처-공원", "2024-01-01", P1_PARK_IN_A);
        area("TEST_PARK", "가상 공원", "출처-공원", "2025-01-01", P2_PARK_IN_B);
        area("TEST_WETLAND", "가상 습지", "출처-습지", "2023-01-01", P3_WETLAND_IN_A);
        p4 = area("NATIONAL_PARK_3KM", "가상 공원 3km", "출처-참고", "2024-06-01", P4_BUFFER_IN_A);
        area("TEST_PRIVATE", "비공개 구역", "출처-비공개", "2024-01-01", P5_PRIVATE_IN_A);
        area("TEST_PARK", "닿기만 하는 공원", "출처-경계", "2024-01-01", P6_TOUCHING_A);

        // 적재기가 적재 끝에 하듯 표시 자료와 읍면동별 겹침을 미리 계산해 둔다.
        assertThat(jdbc.queryForObject("select refresh_protected_area_display()", Boolean.class)).isTrue();
    }

    @AfterAll
    void 임시자료를_정리한다() throws IOException {
        jdbc.execute("drop schema " + SCHEMA + " cascade");
        Files.deleteIfExists(COMPANY_DIR);
    }

    @Test
    void 읍면동_하나는_그룹별로_자른_면적과_그룹끼리_겹친_곳을_한번만_센_합계를_돌려준다() {
        // 실행(When): 지역 A 의 보호지역 요약을 읽는다.
        ProtectedSummary summary = regions.protectedAreas(List.of(A), false);
        double regionKm2 = km2(REGION_A);

        // 검증(Then): 비공개(p5)와 경계만 닿는 도형(p6)은 빠지고, 면적이 큰 순서로 공원 → 습지 → 3km 참고 영역이다.
        assertThat(summary.available()).isTrue();
        assertThat(summary.areas()).extracting(ProtectedSummary.Overlap::id).containsExactly(p1, p0, p4);
        // 검증(Then): 대표 ID·기준일은 선택 지역 밖 조각(p0, p2)까지 포함한 그룹 전체에서 정한다.
        assertOverlap(summary.areas().get(0), p1, "TEST_PARK", "가상 공원 종류", "가상 공원", "출처-공원", "2025-01-01",
                km2(P1_PARK_IN_A), regionKm2);
        assertOverlap(summary.areas().get(1), p0, "TEST_WETLAND", "가상 습지 종류", "가상 습지", "출처-습지", "2026-01-01",
                km2(P3_WETLAND_IN_A), regionKm2);
        assertOverlap(summary.areas().get(2), p4, "NATIONAL_PARK_3KM", "국립공원 3km", "가상 공원 3km", "출처-참고", "2024-06-01",
                km2(P4_BUFFER_IN_A), regionKm2);
        // 검증(Then): 합계는 3km 참고 영역을 빼고, 공원·습지가 겹친 곳은 한 번만 센 합집합 면적이다.
        assertTotal(summary.total(), 2, km2(P1_PARK_IN_A, P3_WETLAND_IN_A), regionKm2);
    }

    @Test
    void 시군구는_같은_그룹의_여러_조각을_한_항목으로_합친다() {
        // 실행(When): A 와 B 를 모두 덮는 시군구 S 의 요약을 읽는다.
        ProtectedSummary summary = regions.protectedAreas(List.of(S), false);

        // 검증(Then): 공원 그룹은 p1·p2 두 조각을 합친 한 항목이다.
        assertSameAsWholeDistrict(summary, km2(REGION_S));
    }

    @Test
    void 여러_읍면동을_함께_고르면_합친_지역_하나와_같은_결과다() {
        // 실행(When): 읍면동 A·B 를 함께 고른다(합치면 시군구 S 와 같은 영역).
        ProtectedSummary summary = regions.protectedAreas(List.of(A, B), false);

        // 검증(Then): 시군구 S 를 고른 것과 목록·합계가 같다.
        assertSameAsWholeDistrict(summary, km2(REGION_A, REGION_B));
    }

    @Test
    void 공개_자료는_있지만_겹치는_보호지역이_없으면_실제_0건이다() {
        // 실행(When): 어떤 보호지역과도 겹치지 않는 지역 C 를 읽는다.
        ProtectedSummary summary = regions.protectedAreas(List.of(C), false);

        // 검증(Then): 자료 없음이 아니라, 자료는 있고 겹침이 0 건이다.
        assertThat(summary.available()).isTrue();
        assertThat(summary.areas()).isEmpty();
        assertTotal(summary.total(), 0, 0, 1);
    }

    @Test
    void 닿는_보호지역이_경계뿐이면_자료는_있고_실제_0건이다() {
        // 실행(When): 공개 보호지역 p6 의 경계에만 닿는 지역 D 를 읽는다(닿는 원본은 있지만 잘린 면적은 0).
        ProtectedSummary summary = regions.protectedAreas(List.of(D), false);

        // 검증(Then): 경계만 닿는 조각은 버려져 목록도 합계도 0 이고, 자료 없음과는 구분된다.
        assertThat(summary.available()).isTrue();
        assertThat(summary.areas()).isEmpty();
        assertTotal(summary.total(), 0, 0, 1);
    }

    @Test
    @Transactional
    void 공개_본_자료가_없거나_3km_참고_영역만_있으면_자료_없음이다() {
        // 준비(Given): 공원·습지를 비공개로 바꿔 공개 자료가 3km 참고 영역뿐인 상태를 만든다(테스트가 끝나면 되돌린다).
        jdbc.update("update protected_kind set is_public = false where code in ('TEST_PARK','TEST_WETLAND')");
        // 실행(When) · 검증(Then): 참고 영역과 겹치더라도 자료 없음이다.
        ProtectedSummary onlyBuffer = regions.protectedAreas(List.of(A), false);
        assertThat(onlyBuffer.available()).isFalse();
        assertThat(onlyBuffer.areas()).isEmpty();
        assertThat(onlyBuffer.total()).isNull();

        // 준비(Given): 3km 참고 영역까지 비공개로 바꿔 공개 자료가 하나도 없게 한다.
        jdbc.update("update protected_kind set is_public = false where code = 'NATIONAL_PARK_3KM'");
        // 실행(When) · 검증(Then): 역시 자료 없음이다.
        ProtectedSummary none = regions.protectedAreas(List.of(A), false);
        assertThat(none.available()).isFalse();
        assertThat(none.areas()).isEmpty();
        assertThat(none.total()).isNull();
    }

    @Test
    void 미리_계산해_두면_공간_교차와_표시_그룹_계산_없이_답한다() {
        // 실행(When): 미리 계산이 최신인 상태에서 읍면동 · 시군구 · 여러 읍면동을 차례로 읽는다.
        //            (값이 원래 계산과 같은지는 위의 테스트들이 같은 상태에서 검증한다)
        for (List<String> codes : List.of(List.of(A), List.of(S), List.of(A, B), List.of(C))) {
            SENT_SQL.clear();
            regions.protectedAreas(codes, false);
            String sent = String.join("\n", SENT_SQL);

            // 검증(Then): 보호지역 원본과의 공간 교차도, 전체 보호지역 대상 표시 그룹 계산도 보내지 않는다.
            assertThat(count(sent, "st_intersection(")).as("%s 교차", codes).isZero();
            assertThat(count(sent, "protected_display_ids as (")).as("%s 표시 그룹", codes).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "update protected_area set source = source",   // 보호지역이 바뀜
            "update admin_region set name = name"           // 행정경계가 바뀜
    })
    @Transactional
    void 자료가_바뀌어_미리_계산이_낡으면_원래_계산으로_같은_결과를_준다(String change) {
        // 준비(Given): 미리 계산한 뒤에 자료가 바뀐 상태를 만든다(테스트가 끝나면 되돌린다).
        jdbc.update(change);

        // 실행(When): 시군구 S 를 읽는다.
        SENT_SQL.clear();
        ProtectedSummary summary = regions.protectedAreas(List.of(S), false);

        // 검증(Then): 낡은 값을 쓰지 않고 원래 계산(공간 교차)으로 같은 결과를 낸다.
        assertThat(count(String.join("\n", SENT_SQL), "st_intersection(")).isEqualTo(1);
        assertSameAsWholeDistrict(summary, km2(REGION_S));
    }

    @Test
    @Transactional
    void 자식_경계가_부모를_빈틈_겹침_없이_나누지_않으면_그_부모만_원래_계산으로_구한다() {
        // 준비(Given): 지역 A 와 겹치는 옛 읍면동이 시군구 S 아래에 남은 채로 다시 미리 계산한다(테스트가 끝나면 되돌린다).
        region("9990103", "가상 옛 A동", "EMD", S, REGION_A);
        assertThat(jdbc.queryForObject("select refresh_protected_area_display()", Boolean.class)).isTrue();

        // 실행(When) · 검증(Then): 자식 값을 더하면 A 를 두 번 세게 되는 S 는 원래 계산으로 구해 값이 그대로다.
        SENT_SQL.clear();
        ProtectedSummary district = regions.protectedAreas(List.of(S), false);
        assertThat(count(String.join("\n", SENT_SQL), "st_intersection(")).isEqualTo(1);
        assertSameAsWholeDistrict(district, km2(REGION_S));

        // 실행(When) · 검증(Then): 읍면동 A 하나는 그대로 미리 계산한 값을 쓴다.
        SENT_SQL.clear();
        regions.protectedAreas(List.of(A), false);
        assertThat(count(String.join("\n", SENT_SQL), "st_intersection(")).isZero();
    }

    @Test
    @Transactional
    void 목록과_합계는_보호지역_교차와_표시_그룹_계산을_한번만_한다() {
        // 준비(Given): 미리 계산을 낡게 만들어 원래 계산으로 답하게 한다.
        makePreparedStale();
        // 실행(When): 기록을 비운 뒤 지역 A 의 요약을 한 번 읽는다.
        SENT_SQL.clear();
        regions.protectedAreas(List.of(A), false);
        String sent = String.join("\n", SENT_SQL);

        // 검증(Then): 요청 하나에서 보낸 SQL 전체를 통틀어, 무거운 공간 교차와 전체 보호지역 대상 표시 그룹 계산이 한 번씩만 나온다.
        //            (합계는 이미 자른 그룹 도형을 다시 합치기만 하고, 보호지역 원본과 교차하지 않는다)
        assertThat(count(sent, "st_intersection(")).isEqualTo(1);
        // 표시 그룹 CTE 는 안에서 OVER display_group 을 두 번 쓰므로, CTE 정의 자체가 몇 번 나오는지 센다
        assertThat(count(sent, "protected_display_ids as (")).isEqualTo(1);
    }

    @Test
    @Transactional
    void 실행_계획에서도_보호지역_교차는_한_곳에서만_계산한다() {
        // 준비(Given): 미리 계산을 낡게 만든 뒤 지역 A 를 한 번 읽어, 공간 교차를 하는 SQL 문장을 잡아 둔다.
        makePreparedStale();
        SENT_SQL.clear();
        regions.protectedAreas(List.of(A), false);
        String clipping = SENT_SQL.stream().filter(sql -> count(sql, "st_intersection(") > 0).findFirst().orElseThrow();

        // 실행(When): 같은 문장의 자리표시자에 값 모양의 리터럴을 넣고 실행 계획을 자세히 본다.
        //            계획의 모양(교차를 펼쳐 복사하는지, 한 번 만들어 두는지)은 값과 상관없다.
        List<String> plan = jdbc.queryForList("EXPLAIN (VERBOSE, COSTS OFF) " + withLiterals(clipping), String.class);

        // 검증(Then): 교차가 한 곳에서만 계산된다. CTE 가 바깥 쿼리로 펼쳐지면 면적 0 거르기와 그룹 합치기에
        //            ST_Intersection 이 각각 복사돼, 같은 원본을 두 번 자르고 계획에도 여러 곳에 나타난다.
        assertThat(count(String.join("\n", plan), "st_intersection(")).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 검증 도우미

    /** 미리 계산한 뒤 보호지역이 바뀐 것처럼 만든다. 같은 테스트 트랜잭션 안에서만 쓰고 끝나면 되돌린다. */
    private void makePreparedStale() {
        jdbc.update("update protected_area set source = source");
    }

    /**
     * JDBC 자리표시자 ? 를 값 모양의 리터럴로 바꾼다. EXPLAIN 만 보려는 용도다.
     * 번호 배열 자리(?::bigint[])는 '{0}', 나머지 글자 자리는 지역 코드 문자열.
     * ($1 로 바꿔 GENERIC_PLAN 을 쓰면 PgJDBC 가 확장 프로토콜로 보내 서버가 바인드 값을 기다리며 실패한다)
     */
    private static String withLiterals(String sql) {
        return sql.replace("?::bigint[]", "'{0}'::bigint[]").replace("?", "'" + A + "'");
    }

    /** 시군구 S 또는 같은 영역(A ∪ B)을 골랐을 때의 기대 결과 */
    private void assertSameAsWholeDistrict(ProtectedSummary summary, double regionKm2) {
        assertThat(summary.available()).isTrue();
        assertThat(summary.areas()).extracting(ProtectedSummary.Overlap::id).containsExactly(p1, p0, p4);
        assertOverlap(summary.areas().get(0), p1, "TEST_PARK", "가상 공원 종류", "가상 공원", "출처-공원", "2025-01-01",
                km2(P1_PARK_IN_A, P2_PARK_IN_B), regionKm2);
        assertOverlap(summary.areas().get(1), p0, "TEST_WETLAND", "가상 습지 종류", "가상 습지", "출처-습지", "2026-01-01",
                km2(P3_WETLAND_IN_A), regionKm2);
        assertOverlap(summary.areas().get(2), p4, "NATIONAL_PARK_3KM", "국립공원 3km", "가상 공원 3km", "출처-참고", "2024-06-01",
                km2(P4_BUFFER_IN_A), regionKm2);
        assertTotal(summary.total(), 2, km2(P1_PARK_IN_A, P2_PARK_IN_B, P3_WETLAND_IN_A), regionKm2);
    }

    private static void assertOverlap(ProtectedSummary.Overlap actual, long id, String kind, String kindName, String name,
            String source, String asOf, double km2, double regionKm2) {
        assertThat(actual.id()).isEqualTo(id);
        assertThat(actual.kind()).isEqualTo(kind);
        assertThat(actual.kindName()).isEqualTo(kindName);
        assertThat(actual.name()).isEqualTo(name);
        assertThat(actual.source()).isEqualTo(source);
        assertThat(actual.asOf()).isEqualTo(asOf);
        assertThat(actual.overlapKm2()).isCloseTo(km2, within(1e-6));
        assertThat(actual.shareOfRegion()).isCloseTo(km2 / regionKm2, within(1e-9));
    }

    private static void assertTotal(ProtectedSummary.Total actual, long designations, double km2, double regionKm2) {
        assertThat(actual).isNotNull();
        assertThat(actual.designations()).isEqualTo(designations);
        assertThat(actual.overlapKm2()).isCloseTo(km2, within(1e-6));
        assertThat(actual.shareOfRegion()).isCloseTo(km2 / regionKm2, within(1e-9));
    }

    /** 도형들을 합친 넓이(km²). 저장소와 같은 방식(지구 곡면 면적)이지만 기대값을 저장소 SQL 과 따로 계산한다. */
    private double km2(String... wkts) {
        return jdbc.queryForObject("""
                SELECT ST_Area(ST_UnaryUnion(ST_Collect(ST_GeomFromText(w, 4326)))::geography) / 1000000
                FROM unnest(string_to_array(?, ';')) w
                """, Double.class, String.join(";", wkts));
    }

    private static long count(String text, String token) {
        String lower = text.toLowerCase(Locale.ROOT);
        long n = 0;
        for (int i = lower.indexOf(token); i >= 0; i = lower.indexOf(token, i + token.length())) n++;
        return n;
    }

    // ------------------------------------------------------------------ 가상 자료

    private void region(String code, String name, String level, String parent, String wkt) {
        jdbc.update("""
                insert into admin_region(code, name, full_name, level, parent_code, geom, source)
                values (?, ?, ?, ?, ?, ST_Multi(ST_GeomFromText(?, 4326)), '가상')
                """, code, name, "가상도 " + name, level, parent, wkt);
    }

    private void kind(String code, String name, boolean isPublic) {
        jdbc.update("insert into protected_kind(code, name, sensitive_area, is_public) values (?, ?, true, ?)",
                code, name, isPublic);
    }

    private long area(String kind, String name, String source, String sourceDate, String wkt) {
        return jdbc.queryForObject("""
                insert into protected_area(kind, name, geom, source, source_date)
                values (?, ?, ST_Multi(ST_GeomFromText(?, 4326)), ?, ?::date) returning id
                """, Long.class, kind, name, wkt, source, sourceDate);
    }

    private static String rect(double west, double south, double east, double north) {
        return String.format(Locale.ROOT, "POLYGON((%s %s,%s %s,%s %s,%s %s,%s %s))",
                west, south, east, south, east, north, west, north, west, south);
    }

    /** 여러 직사각형(POLYGON WKT)을 떨어진 조각으로 가진 MULTIPOLYGON WKT */
    private static String multi(String... polygons) {
        List<String> parts = java.util.Arrays.stream(polygons).map(polygon -> polygon.substring("POLYGON".length())).toList();
        return "MULTIPOLYGON(" + String.join(",", parts) + ")";
    }

    private static Path emptyDirectory() {
        try {
            return Files.createTempDirectory("terre-region-company-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** DataSource 를 감싸 DB 로 보내는 SQL 문장을 SENT_SQL 에 적는다(JdbcTemplate 내부 호출 횟수와 무관하게 실제 왕복만 센다). */
    @TestConfiguration
    static class SqlRecorderConfig {
        @Bean
        static BeanPostProcessor recordSentSql() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (!(bean instanceof DataSource dataSource)) return bean;
                    return Proxy.newProxyInstance(DataSource.class.getClassLoader(), new Class<?>[] {DataSource.class},
                            (proxy, method, args) -> {
                                Object result = invoke(method, dataSource, args);
                                return result instanceof Connection connection ? recording(connection) : result;
                            });
                }
            };
        }

        private static Connection recording(Connection connection) {
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("prepareStatement") && args != null && args[0] instanceof String sql) {
                            SENT_SQL.add(sql);
                        }
                        Object result = invoke(method, connection, args);
                        // 인자 없는 SQL 은 createStatement 뒤 execute*(sql) 로 나가므로 그쪽도 적는다
                        return result instanceof Statement statement && !(result instanceof PreparedStatement)
                                ? recording(statement) : result;
                    });
        }

        private static Statement recording(Statement statement) {
            return (Statement) Proxy.newProxyInstance(Statement.class.getClassLoader(), new Class<?>[] {Statement.class},
                    (proxy, method, args) -> {
                        if (method.getName().startsWith("execute") && args != null && args[0] instanceof String sql) {
                            SENT_SQL.add(sql);
                        }
                        return invoke(method, statement, args);
                    });
        }

        private static Object invoke(java.lang.reflect.Method method, Object target, Object[] args) throws Throwable {
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
    }
}
