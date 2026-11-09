package kr.terre.domain.assessment;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.assessment.presentation.AssessmentResponse;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import kr.terre.global.security.actor.MemberRole;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 같은 개념을 두 경로가 각자 구현한 자리에서, 두 답이 어긋나지 않는지 본다.
 *
 * <p>이 저장소에는 같은 것을 두 번 구현한 자리가 여럿 있다. 화면이 읽는 길과 보고서가 읽는 길,
 * 사업장 주변 조회와 진단, 근거를 만드는 서비스와 그것을 부르는 쪽이 각각 따로 있다. 각 경로는
 * 자기 기대값으로만 검증돼 왔기 때문에, 둘이 어긋나도 모든 테스트가 통과한다.
 *
 * <p>그래서 여기서는 기능 하나를 보지 않고 <b>두 경로의 답이 같은지</b>만 본다. 어느 쪽이 맞는지는
 * 따지지 않는다 — 다르다는 사실 자체가 결함이다.
 */
@Tag("integration")
@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class AssessmentPathConsistencyIntegrationTest {

    static final String SCHEMA = "assessment_consistency_it_" + UUID.randomUUID().toString().replace("-", "");
    static final Actor ADMIN = new Actor(1000, MemberRole.ADMIN, null);

    @Autowired JdbcTemplate db;
    @Autowired AssessmentService service;

    @DynamicPropertySource
    static void isolate(DynamicPropertyRegistry p) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || !url.matches(
                "jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_tiles_test(?:\\?.*)?")) {
            throw new IllegalStateException("전용 로컬·CI terre_tiles_test DB만 사용합니다.");
        }
        p.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        p.add("spring.flyway.schemas", () -> SCHEMA);
        p.add("spring.flyway.default-schema", () -> SCHEMA);
        p.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        p.add("terre.company-dir", () -> Path.of("build", SCHEMA, "empty-company").toAbsolutePath().toString());
        p.add("terre.company-mapping-file", () -> "");
        p.add("terre.admin-password", () -> "");
    }

    static ActorAuthenticationToken token() {
        return new ActorAuthenticationToken(
                Jwt.withTokenValue("synthetic-consistency-only").header("alg", "none").subject("1000").build(),
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), ADMIN);
    }

    @BeforeEach
    void fixtures() {
        assertThat(db.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        db.execute("TRUNCATE organization,member,industry,pressure_type,energy_source,table_version,issue_type,"
                + "activity_type,protected_kind,protected_area,admin_region,species CASCADE");
        // 반경 설정은 테스트마다 덮어쓰므로 여기서 기본값을 박아 둔다. app_setting 은 비우지 않는다 —
        // 마이그레이션이 심어 둔 hex.*·priority.* 까지 날아가 앱이 뜨지 못한다. 대신 늘 같은 값에서 시작하게 해,
        // 어느 테스트가 먼저 돌았는지에 결과가 달라지지 않도록 한다.
        radii("5");
        db.update("INSERT INTO organization(id,name,contract_status) VALUES(100,'Synthetic','ACTIVE')");
        db.update("INSERT INTO member(id,email,password_hash,name,role,status) "
                + "VALUES(1000,'consistency@example.test','unused','Synthetic','ADMIN','ACTIVE')");
        db.update("INSERT INTO industry(code,name,scheme,energy_mode) VALUES('35111','Synthetic industry','KSIC11','none')");
        db.update("INSERT INTO site(id,org_id,name,industry_code,geom,area_ha) "
                + "VALUES(1,100,'Synthetic site','35111',ST_SetSRID(ST_MakePoint(127,35),4326),2.5)");
        db.update("INSERT INTO table_version(id,kind,label,active,data_version) "
                + "VALUES(100,'INDUSTRY_PRESSURE','Synthetic',true,'consistency'),(200,'ISSUE_ACTIVITY','Synthetic',true,'consistency')");

        // 압력 13개. P01 은 높음, P02 는 자료 없음(ND) 으로 둬서 "산정 불가" 이슈가 실제로 생기게 한다.
        for (int i = 1; i <= 13; i++) {
            String code = "P%02d".formatted(i);
            db.update("INSERT INTO pressure_type(code,name,driver,sort,scheme) VALUES(?,?,'Synthetic',?,'ENCORE')", code, code, i);
            String level = "P02".equals(code) ? "ND" : "H";
            db.update("INSERT INTO industry_pressure(version_id,industry_code,pressure_code,level,score) VALUES(100,'35111',?,?,?)",
                    code, level, "ND".equals(level) ? null : 0.8);
        }
        db.update("UPDATE pressure_level SET score=CASE code WHEN 'VH' THEN 5 WHEN 'H' THEN 4 WHEN 'M' THEN 3 "
                + "WHEN 'L' THEN 2 WHEN 'VL' THEN 1 ELSE 0 END");
        db.update("UPDATE pressure_level SET label=code");
        db.update("UPDATE location_level SET score=CASE code WHEN 'HIGH' THEN 3 WHEN 'MID' THEN 2 ELSE 0 END");
        db.update("INSERT INTO activity_type(code,name,group_code,group_name,scheme) VALUES('A1','Synthetic','G','Synthetic','TEST')");
        issue("I_OK", 1, "P01");
        issue("I_ND", 2, "P02");
        db.update("INSERT INTO app_setting(key,value) VALUES ('plan.paywall_enabled','false') "
                + "ON CONFLICT(key) DO UPDATE SET value=EXCLUDED.value");
        SecurityContextHolder.getContext().setAuthentication(token());
    }

    void issue(String code, int sort, String pressure) {
        db.update("INSERT INTO issue_type(code,name,pressure_codes,input_codes,scheme,sort) "
                + "VALUES(?,?,ARRAY[?]::varchar[],ARRAY[]::varchar[],'TEST',?)", code, code, pressure, sort);
        db.update("INSERT INTO issue_activity(version_id,issue_code,activity_code,fit_score) VALUES(200,?,'A1',0.8)", code);
    }

    /** 사업장 둘레에 보호종 관측을 심는다. 등급이 있어야 멸종위기 집계에 들어간다. */
    void species(String ktsn, String name, String grade, double lat, double lng) {
        db.update("INSERT INTO species(ktsn,korean_name,scientific_name,taxon_group,endangered_grade,source) "
                + "VALUES(?,?,?,?,?,'Synthetic') ON CONFLICT(ktsn) DO NOTHING", ktsn, name, name, "T", grade);
        // 사업장(127,35)을 품는 읍면동 한 칸. 관측은 프로젝트에 매여 있어서 둘 다 있어야 한다.
        db.update("INSERT INTO admin_region(code,name,full_name,level,geom,source) "
                + "VALUES('TESTEMD','합성 읍면동','합성시 합성면','EMD',"
                + "ST_Multi(ST_MakeEnvelope(126.9,34.9,127.1,35.1,4326)),'Synthetic') ON CONFLICT(code) DO NOTHING");
        db.update("INSERT INTO customer_project(id,org_id,region_code,start_month,created_by) "
                + "SELECT 1,100,'TESTEMD','2026-11',1000 WHERE NOT EXISTS(SELECT 1 FROM customer_project WHERE id=1)");
        db.update("INSERT INTO species_observation"
                + "(project_id,upload_no,row_no,species_name,ktsn,grade,geom,observed_on,observed_precision) "
                + "VALUES(1,1,?,?,?,?,ST_SetSRID(ST_MakePoint(?,?),4326),DATE '2026-10-01','DAY')",
                db.queryForObject("SELECT coalesce(max(row_no),0)+1 FROM species_observation", Integer.class),
                name, ktsn, grade, lng, lat);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @AfterAll
    void cleanup() {
        db.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    /**
     * 저장한 요약은 저장한 이슈를 전부 설명해야 한다.
     *
     * <p>화면은 {@link AssessmentResponse} 가 이슈 목록에서 그룹 건수를 다시 세고, 보고서는 진단이 저장할 때
     * 적어 둔 요약을 읽는다. 두 경로가 같은 진단을 두고 다른 수를 말하면 안 된다.
     *
     * <p>해당 없음(NOT_RELEVANT)만 명세상 건수에서 빠진다(F-14).
     */
    @Test
    void 저장한_요약의_건수_합은_저장한_이슈_수와_같다() {
        long id = service.saveAssessment(ADMIN, 1).id();

        long storedIssues = db.queryForObject("""
                SELECT count(*) FROM assessment a, LATERAL jsonb_array_elements(a.result_snapshot->'issues') i
                WHERE a.id=? AND i->>'group' <> 'NOT_RELEVANT'
                """, Long.class, id);
        long summarised = db.queryForObject("""
                SELECT coalesce((summary->'issues'->>'first')::int,0)
                     + coalesce((summary->'issues'->>'check')::int,0)
                     + coalesce((summary->'issues'->>'reference')::int,0)
                     + coalesce((summary->'issues'->>'incalculable')::int,0)
                FROM assessment WHERE id=?
                """, Long.class, id);

        assertThat(summarised)
                .as("저장한 이슈 %d건 중 요약이 설명하는 건수", storedIssues)
                .isEqualTo(storedIssues);
    }

    /**
     * 보호종 수는 최소 공개 반경보다 좁은 범위로 내보내지 않는다.
     *
     * <p>사업장 주변 조회는 {@code species.min_display_radius_km} 를 바닥으로 쓰는데, 진단은 그 설정을
     * 읽지 않고 {@code analysis.core_radius_km} 로만 조회한다. 기준 반경을 최소 공개 반경보다 좁게 두면
     * 진단 쪽만 좁은 범위의 멸종위기종 수를 그대로 내보낸다.
     *
     * <p>관측 위치를 역추적할 수 없게 하려는 규칙이라(F-09), 경로마다 달라선 안 된다.
     */
    @Test
    void 기준_반경이_최소_공개_반경보다_좁으면_진단도_보호종_수를_내보내지_않는다() {
        species("T0001", "합성 멸종위기종", "I", 35.001, 127.001);

        // 0) 전제 — 관측이 실제로 들어갔고 종 사전과 이어져 있는지부터 본다.
        assertThat(db.queryForObject("""
                SELECT count(*) FROM species_observation o JOIN species s ON s.ktsn=o.ktsn
                WHERE o.geom IS NOT NULL AND s.endangered_grade IN ('I','II')
                """, Long.class))
                .as("전제: 등급 있는 보호종 관측 행 수")
                .isPositive();

        // 1) 전제 — 넓은 반경에서는 이 종이 실제로 잡혀야 한다. 여기서 실패하면 뒤 단언은 의미가 없다.
        radii("5");
        Integer wide = exposedEndangered(service.saveAssessment(ADMIN, 1).id());
        assertThat(wide)
                .as("전제: 기준 반경 5km 에서 잡힌 멸종위기종 수 (픽스처가 제대로 깔렸는지 확인)")
                .isNotNull().isPositive();

        // 2) 본론 — 기준 반경만 최소 공개 반경 아래로 낮춘다. 사업장 주변 조회는 이때 가리는데 진단은 가리지 않는다.
        radii("1");
        Integer narrow = exposedEndangered(service.saveAssessment(ADMIN, 1).id());
        assertThat(narrow)
                .as("기준 반경 1km < 최소 공개 반경 5km 인데 진단이 내보낸 멸종위기종 수")
                .isNull();

        // 3) 가림은 한 칸만으로는 끝나지 않는다. 종 근거가 요약에 따로 적어 두는 수(endangeredVerified)와
        //    종 근거 묶음(speciesEvidence)도 같은 반경 규칙을 따라야 한다. 한 칸만 가리면 화면과 보고서가
        //    다른 칸에서 같은 숫자를 그대로 보여 준다(F-09).
        long narrowId = service.saveAssessment(ADMIN, 1).id();
        assertThat(db.queryForObject(
                "SELECT (summary->>'endangeredVerified') FROM assessment WHERE id=?", String.class, narrowId))
                .as("같이 가려야 할 승인 보호종 수(endangeredVerified)")
                .isNull();
        assertThat(db.queryForObject(
                "SELECT summary->'speciesEvidence' IS NOT NULL FROM assessment WHERE id=?", Boolean.class, narrowId))
                .as("같이 가려야 할 종 근거 묶음(speciesEvidence)")
                .isFalse();
    }

    /** 기준 반경을 바꾼다. 분석 반경은 기본값(1,5,10km), 최소 공개 반경은 5km 로 고정한다. */
    void radii(String coreKm) {
        radii("1,5,10", coreKm);
    }

    /** 분석 반경과 기준 반경을 바꾼다. 최소 공개 반경은 5km 로 고정한다. */
    void radii(String radiiKm, String coreKm) {
        db.update("INSERT INTO app_setting(key,value) VALUES ('analysis.radii_km',?),"
                + "('analysis.core_radius_km',?),('species.min_display_radius_km','5') "
                + "ON CONFLICT(key) DO UPDATE SET value=EXCLUDED.value", radiiKm, coreKm);
    }

    /**
     * 분석 반경 설정의 순서·중복이 달라도 진단 저장과 종 근거가 같은 반경 목록을 써야 한다.
     *
     * <p>진단은 설정을 적힌 순서 그대로 {@code assessment.radius_m} 에 넣는데, 종 근거는 같은 설정을
     * 정렬·중복 제거해서 쓰고, 저장할 때 두 배열이 같은지 비교한다({@code a.radius_m=?::integer[]}).
     * 같은 설정을 두 경로가 따로 다듬으면 배열이 달라져 진단 저장 자체가 거절된다.
     *
     * <p>사업장 주변 조회({@code SiteNearbyRadii})도 정렬·중복 제거한 목록을 쓴다. 그래서 기대값도 그 목록이다.
     */
    @ParameterizedTest
    @ValueSource(strings = {"10,5,1", "1,5,5,10"})
    void 분석_반경의_순서나_중복이_달라도_진단과_종_근거가_같은_반경_목록을_쓴다(String radiiKm) {
        radii(radiiKm, "5");
        species("T0004", "합성 멸종위기종 넷", "I", 35.001, 127.001);

        // 1) 저장이 거절되지 않아야 한다. 어긋나면 여기서 SPECIES_EVIDENCE_CONFLICT 로 터진다.
        long id = service.saveAssessment(ADMIN, 1).id();

        // 2) 진단 행의 반경과 설정 스냅샷의 반경이 같은 정렬·중복 제거 목록이다.
        assertThat(db.queryForObject("SELECT array_to_string(radius_m, ',') FROM assessment WHERE id=?", String.class, id))
                .as("assessment.radius_m (설정 '%s')", radiiKm)
                .isEqualTo("1000,5000,10000");
        assertThat(db.queryForObject("SELECT settings->>'radiiM' FROM assessment WHERE id=?", String.class, id))
                .as("assessment.settings.radiiM (설정 '%s')", radiiKm)
                .isEqualTo("[1000, 5000, 10000]");

        // 3) 종 근거가 실제로 남았고, 근거마다 붙은 반경이 진단 행의 반경 목록 안에 있다.
        assertThat(db.queryForObject("SELECT summary->'speciesEvidence' IS NOT NULL FROM assessment WHERE id=?",
                Boolean.class, id))
                .as("요약에 남아 있어야 할 종 근거(speciesEvidence)")
                .isTrue();
        assertThat(db.queryForObject("""
                SELECT count(*) FROM spatial_finding f JOIN assessment a ON a.id=f.assessment_id
                WHERE f.assessment_id=? AND f.kind='SPECIES' AND f.radius_m = ANY(a.radius_m)
                """, Long.class, id))
                .as("진단 행의 반경 목록 안에 있는 종 근거 행 수")
                .isPositive()
                .isEqualTo(db.queryForObject(
                        "SELECT count(*) FROM spatial_finding WHERE assessment_id=? AND kind='SPECIES'", Long.class, id));
    }

    /**
     * 진단이 내보낸 반경 안 멸종위기종 수.
     *
     * <p>저장은 {@code spatial} 칸에 한다. 화면 응답에서 {@code summary} 아래로 보이는 것은
     * {@code AssessmentResponse} 가 두 칸을 합쳐 주기 때문이다.
     */
    Integer exposedEndangered(long assessmentId) {
        return db.queryForObject("SELECT (spatial->>'endangeredWithinCore')::int FROM assessment WHERE id=?",
                Integer.class, assessmentId);
    }

    /**
     * 보호종이 반경 안에 있으면 진단이 그 근거를 남겨야 한다.
     *
     * <p>{@code AssessmentSpeciesEvidenceService} 가 종 근거를 만들고 신뢰도를 매기지만, 진단 저장 경로가
     * 그 서비스를 부르지 않는다. 보고서 쪽은 같은 서비스의 읽기만 쓰기 때문에 읽을 것이 영영 생기지 않는다.
     *
     * <p>이 연결이 없으면 검토에서 승인한 종도 Verified 로 올라오지 못한다(F-30).
     */
    @Test
    void 반경_안에_보호종이_있으면_진단이_종_근거를_남긴다() {
        radii("5");
        species("T0002", "합성 멸종위기종 둘", "I", 35.001, 127.001);

        long id = service.saveAssessment(ADMIN, 1).id();

        // 전제 — 그 종이 반경 안에 있다고 진단 스스로 적어 뒀다. 그러면 근거도 남아야 한다.
        assertThat(exposedEndangered(id))
                .as("전제: 진단이 센 반경 안 멸종위기종 수")
                .isNotNull().isPositive();

        long speciesFindings = db.queryForObject(
                "SELECT count(*) FROM spatial_finding WHERE assessment_id=? AND kind='SPECIES'", Long.class, id);
        assertThat(speciesFindings)
                .as("반경 안 멸종위기종이 있는데 진단이 남긴 종 근거 행 수")
                .isPositive();

        // 종 근거는 요약에도 함께 적힌다. 진단 저장이 그 뒤에 요약을 통째로 다시 쓰면 이 내용이 사라진다 —
        // 행만 보고 끝내면 그 덮어쓰기를 놓친다.
        assertThat(db.queryForObject("SELECT summary->'speciesEvidence' IS NOT NULL FROM assessment WHERE id=?",
                Boolean.class, id))
                .as("요약에 남아 있어야 할 종 근거(speciesEvidence)")
                .isTrue();
        assertThat(db.queryForObject("SELECT (summary->>'endangeredVerified') IS NOT NULL FROM assessment WHERE id=?",
                Boolean.class, id))
                .as("요약에 남아 있어야 할 승인 종 수(endangeredVerified)")
                .isTrue();

        // 종 근거 SQL 은 승인 종 문장을 summary.locationReasons 에 "이어 붙인다". 진단이 위치 문장을 공간
        // 분석 값(spatial)에만 넣으면 요약 쪽엔 이어 붙일 바탕이 없어 빈 배열만 생긴다. 조회(GET) 응답은
        // 요약을 먼저 보므로(AssessmentResponse.firstStrings) 그 빈 배열이 위치 문장을 가려 버린다.
        assertThat(db.queryForObject(
                "SELECT jsonb_array_length(coalesce(summary->'locationReasons','[]'::jsonb)) FROM assessment WHERE id=?",
                Integer.class, id))
                .as("요약의 위치 근거 문장 수 — 비어 있으면 조회 응답에서 위치 근거가 통째로 가려진다")
                .isPositive();
    }

    /**
     * 저장 직후 돌려준 요약과 다시 읽은 요약이 같아야 한다.
     *
     * <p>앞의 검사들은 DB 에 적힌 값만 본다. 그런데 진단 저장은 DB 에 다 쓴 뒤, 쓰기 전에 만들어 둔
     * 메모리 값을 그대로 돌려준다. 종 근거는 raw SQL 로 요약을 고치므로 그 내용이 반환값에는 없다.
     *
     * <p>그래서 같은 진단인데 방금 저장한 화면(POST)과 다시 연 화면(GET)이 다른 답을 한다.
     * 이 브랜치가 없애려는 바로 그 병이라, 저장 경로 안에서도 한 번 더 막는다.
     */
    @Test
    void 저장_직후_돌려준_요약과_다시_읽은_요약이_같다() {
        radii("5");
        species("T0003", "합성 멸종위기종 셋", "I", 35.001, 127.001);
        // 검토에서 이 종을 후보유지(KEEP)로 승인해 둔다. 그래야 종 근거 SQL 이 요약에 승인 종 수(endangeredVerified)와
        // Verified 문장을 더한다 — 반환값에서 빠지기 쉬운 칸이 바로 이 둘이라, 실제로 생기게 해 놓고 비교한다.
        keep("T0003", "합성 멸종위기종 셋");

        var saved = service.saveAssessment(ADMIN, 1);
        var reread = service.latest(ADMIN, 1).orElseThrow();

        // 전제 — 다시 읽은 쪽에는 종 근거와 승인 결과가 들어 있다. 없으면 이 비교가 아무것도 증명하지 않는다.
        assertThat(reread.summary())
                .as("전제: 다시 읽은 요약에 들어 있어야 할 종 근거")
                .containsKey("speciesEvidence");
        assertThat(((Number) reread.summary().get("endangeredVerified")).longValue())
                .as("전제: 다시 읽은 요약의 승인 보호종 수")
                .isEqualTo(1L);
        assertThat(reread.summary().get("locationReasons")).asInstanceOf(InstanceOfAssertFactories.LIST)
                .as("전제: 다시 읽은 요약의 위치 근거에 들어 있어야 할 승인(Verified) 문장")
                .contains(VERIFIED_REASON);

        // 본론 — 저장 직후 돌려준 요약이 승인 수·Verified 문장까지 다시 읽은 것과 같아야 한다.
        assertThat(saved.summary())
                .as("저장 직후 돌려준 요약 — 다시 읽은 것과 같아야 한다")
                .isEqualTo(reread.summary());
    }

    /** 종 근거가 승인 보호종이 1종일 때 요약의 위치 근거에 더하는 문장. */
    static final String VERIFIED_REASON = "그중 1종은 컨설턴트가 검토 · 승인한 근거가 있습니다(Verified)";

    /** 사업장이 있는 읍면동에서 이 종의 후보를 후보유지(KEEP)로 승인해 둔다. species() 로 읍면동을 먼저 깔아야 한다. */
    void keep(String ktsn, String name) {
        db.update("INSERT INTO species_candidate(region_code,ktsn,species_name,source_kind,source_label,source_ref,status) "
                + "VALUES('TESTEMD',?,?,'PUBLIC_RECORD','합성 공개자료',?,'KEEP')", ktsn, name, ktsn);
    }
}
