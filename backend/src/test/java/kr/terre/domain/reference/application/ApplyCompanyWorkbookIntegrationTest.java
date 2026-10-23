package kr.terre.domain.reference.application;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import kr.terre.domain.disclosure.application.FrameworkService;
import kr.terre.domain.member.application.OnboardingService;
import kr.terre.domain.member.model.UserType;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import kr.terre.domain.reference.model.CompanyWorkbookApplyResult;
import kr.terre.domain.reference.model.CompanyWorkbookData;
import kr.terre.domain.reference.model.CompanyWorkbookData.Activity;
import kr.terre.domain.reference.model.CompanyWorkbookData.EnergySource;
import kr.terre.domain.reference.model.CompanyWorkbookData.Indicator;
import kr.terre.domain.reference.model.CompanyWorkbookData.Industry;
import kr.terre.domain.reference.model.CompanyWorkbookData.IndustryLink;
import kr.terre.domain.reference.model.CompanyWorkbookData.Isic;
import kr.terre.domain.reference.model.CompanyWorkbookData.Issue;
import kr.terre.domain.reference.model.CompanyWorkbookData.Pressure;
import kr.terre.domain.reference.model.CompanyWorkbookData.Rules;
import kr.terre.domain.reference.model.CompanyWorkbookData.Source;
import kr.terre.domain.reference.model.CompanyWorkbookValidator;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

/** 시험용 자료만 클래스 전용 스키마에 적재한다. 기존 개발 데이터는 건드리지 않는다. */
@Tag("integration")
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApplyCompanyWorkbookIntegrationTest {
    private static final String SCHEMA = "workbook_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final String[] DATA_TABLES = {"site", "org_framework", "member", "organization", "indicator",
            "industry_pressure", "energy_source_pressure", "issue_activity", "table_version", "industry_isic",
            "isic", "industry", "activity_type", "issue_type", "energy_source", "pressure_type", "data_source"};

    @Autowired ApplyCompanyWorkbookService service;
    @Autowired ValidateCompanyWorkbookService validator;
    @Autowired JdbcTemplate jdbc;
    @Autowired FrameworkService frameworks;
    @Autowired OnboardingService onboarding;
    @MockitoSpyBean CompanyWorkbookApplyRepository repository;

    @DynamicPropertySource
    static void isolatedSchema(DynamicPropertyRegistry properties) {
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        properties.add("spring.datasource.hikari.connection-init-sql", () -> "SET search_path TO " + SCHEMA + ", public");
        properties.add("terre.company-dir", () -> "./build/" + SCHEMA + "/no-company-files");
    }

    @BeforeEach
    void resetOnlyOurSchema() {
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        var qualified = java.util.Arrays.stream(DATA_TABLES).map(table -> SCHEMA + "." + table).toList();
        jdbc.execute("TRUNCATE TABLE " + String.join(", ", qualified) + " RESTART IDENTITY CASCADE");
    }

    @AfterAll
    void dropOnlyOurSchema() {
        assertThat(SCHEMA).matches("workbook_it_[a-f0-9]{32}");
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @Test
    void 새_DB에_전체_표와_버전을_적용하고_공시_4종으로_첫_설정을_저장한다() {
        var applied = service.apply(workbook(1), hash(1));

        assertThat(applied.applied()).isTrue();
        assertThat(applied.versions()).containsOnlyKeys("INDUSTRY_PRESSURE", "ISSUE_ACTIVITY", "FRAMEWORK_INDICATOR");
        assertThat(count("industry")).isEqualTo(2);
        assertThat(count("isic")).isEqualTo(2);
        assertThat(count("industry_isic")).isEqualTo(3);
        assertThat(count("pressure_type")).isEqualTo(13);
        assertThat(count("industry_pressure")).isEqualTo(26);
        assertThat(count("energy_source_pressure")).isEqualTo(13);
        assertThat(count("issue_type")).isEqualTo(1);
        assertThat(count("activity_type")).isEqualTo(2);
        assertThat(count("issue_activity")).isEqualTo(2);
        assertThat(count("indicator")).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from table_version where active", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from table_version where file_sha256 = ? and data_version = ? and ref_date = ?",
                Integer.class, hash(1), "test-v1", LocalDate.of(2026, 10, 22))).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from industry_isic where encore_match = 'class' and encore_row_id = 'test-row'",
                Integer.class)).isEqualTo(3);
        assertThat(frameworks.findAll()).extracting(kr.terre.domain.disclosure.model.Framework::code)
                .containsExactlyInAnyOrder("TNFD", "GRI101", "ESRS_E4", "CDSB");

        long orgId = organization();
        long memberId = jdbc.queryForObject("insert into member (org_id, email, password_hash, name, role, status) "
                + "values (?, ?, 'test', '시험 회원', 'CORP', 'ACTIVE') returning id", Long.class,
                orgId, UUID.randomUUID() + "@example.test");
        onboarding.complete(memberId, UserType.ESG, List.of("TNFD", "GRI101", "ESRS_E4", "CDSB"));
        assertThat(jdbc.queryForObject("select count(*) from org_framework where org_id = ?", Integer.class, orgId)).isEqualTo(4);
        assertThat(jdbc.queryForObject("select onboarded_at is not null from member where id = ?", Boolean.class, memberId)).isTrue();
    }

    @Test
    void 같은_파일은_다시_적용하거나_새_버전을_만들지_않는다() {
        service.apply(workbook(1), hash(1));
        var before = snapshot();

        var repeated = service.apply(workbook(1), hash(1));

        assertThat(repeated.applied()).isFalse();
        assertThat(repeated.versions()).isEmpty();
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 새_파일은_이전_대조표를_남기고_버전을_전환하며_사업장_참조를_유지한다() {
        var previous = service.apply(workbook(1), hash(1));
        long siteId = jdbc.queryForObject("insert into site (org_id, name, geom, industry_code) "
                + "values (?, '시험 사업장', ST_SetSRID(ST_MakePoint(127, 37), 4326), '01110') returning id",
                Long.class, organization());
        long indicatorId = jdbc.queryForObject("select id from indicator where code = 'TEST_EVID01'", Long.class);

        var current = service.apply(workbook(2), hash(2));

        assertThat(current.applied()).isTrue();
        assertThat(count("table_version")).isEqualTo(6);
        assertThat(count("industry_pressure")).isEqualTo(52);
        assertThat(count("energy_source_pressure")).isEqualTo(26);
        assertThat(count("issue_activity")).isEqualTo(4);
        for (var entry : previous.versions().entrySet()) {
            assertThat(jdbc.queryForObject("select active from table_version where id = ?", Boolean.class, entry.getValue())).isFalse();
            assertThat(current.versions().get(entry.getKey())).isNotEqualTo(entry.getValue());
        }
        assertThat(jdbc.queryForObject("select industry_code from site where id = ?", String.class, siteId)).isEqualTo("01110");
        assertThat(jdbc.queryForObject("select name from industry where code = '01110'", String.class)).isEqualTo("시험 업종 2");
        assertThat(jdbc.queryForObject("select id from indicator where code = 'TEST_EVID01'", Long.class)).isEqualTo(indicatorId);
    }

    @Test
    void 공시_지표까지_저장한_뒤_실패하면_전체_적용과_버전_전환이_롤백된다() {
        service.apply(workbook(1), hash(1));
        var before = snapshot();
        doThrow(new IllegalStateException("시험용 마지막 단계 실패")).when(repository).activate(anyMap());
        try {
            assertThatThrownBy(() -> service.apply(workbook(2), hash(2)))
                    .isInstanceOf(RuntimeException.class).hasRootCauseMessage("시험용 마지막 단계 실패");
            assertThat(snapshot()).isEqualTo(before);
        } finally {
            reset(repository);
        }
    }

    @Test
    void 선택_시트가_없으면_기존_연결과_규칙과_발전원과_공시_지표를_유지한다() {
        service.apply(workbook(1), hash(1));
        var links = rows("industry_isic");
        var indicators = rows("indicator");
        var pressures = rows("pressure_type");
        var levels = rows("pressure_level");
        var matrix = rows("priority_matrix");
        var energy = rows("energy_source");

        var applied = service.apply(withoutOptionalSheets(workbook(2)), hash(2));

        assertThat(applied.applied()).isTrue();
        assertThat(applied.versions()).doesNotContainKey("FRAMEWORK_INDICATOR");
        assertThat(rows("industry_isic")).isEqualTo(links);
        assertThat(rows("indicator")).isEqualTo(indicators);
        assertThat(rows("pressure_type")).isEqualTo(pressures);
        assertThat(rows("pressure_level")).isEqualTo(levels);
        assertThat(rows("priority_matrix")).isEqualTo(matrix);
        assertThat(rows("energy_source")).isEqualTo(energy);
        assertThat(count("energy_source_pressure")).isEqualTo(26);
        assertThat(count("table_version")).isEqualTo(5);
        assertThat(jdbc.queryForObject("select count(*) from table_version where kind = 'FRAMEWORK_INDICATOR' and active",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void 최초_적용에_05_없이_미등록_자동_발전원을_참조하면_전체_저장을_거부한다() throws Exception {
        var validation = workbookWithoutEnergySheet(1, "TEST_E01");
        var before = snapshot();

        assertThatThrownBy(() -> service.apply(validation, hash(1)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 기존_DB에_05_없이_미등록_자동_발전원을_참조하면_기존_자료와_활성_버전을_보존한다() throws Exception {
        service.apply(workbook(1), hash(1));
        var validation = workbookWithoutEnergySheet(2, "NOT_IN_DB");
        var before = snapshot();

        assertThatThrownBy(() -> service.apply(validation, hash(2)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t "})
    void 최초_적용에_05가_있어도_자동_발전원_연결이_비면_빈_DB를_유지한다(String energySource) throws Exception {
        var validation = parsedWorkbook(1, energySource, "TEST_E02");
        var before = snapshot();

        assertMissingAutoEnergy(validation);
        var result = service.apply(validation, hash(1));

        assertThat(result.applied()).isFalse();
        assertThat(result.versions()).isEmpty();
        assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t "})
    void 기존_DB에_05가_있어도_자동_발전원_연결이_비면_기존_자료와_활성_버전을_보존한다(String energySource) throws Exception {
        assertThat(service.apply(workbook(1), hash(1)).applied()).isTrue();
        var validation = parsedWorkbook(2, energySource, "TEST_E02");
        var before = snapshot();

        assertMissingAutoEnergy(validation);
        var result = service.apply(validation, hash(2));

        assertThat(result.applied()).isFalse();
        assertThat(result.versions()).isEmpty();
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 기존_DB에_없는_자동_발전원도_05에_모든_압력이_있으면_새_버전으로_적용한다() throws Exception {
        var previous = service.apply(workbook(1), hash(1));
        assertThat(jdbc.queryForObject("select count(*) from energy_source where code = ?",
                Integer.class, "TEST_E02")).isZero();
        var validation = parsedWorkbook(2, "TEST_E02", "TEST_E02");
        assertThat(validation.errors()).isEmpty();
        assertThat(validation.ok()).isTrue();

        var result = service.apply(validation, hash(2));

        assertThat(result.applied()).isTrue();
        assertThat(result.versions()).containsOnlyKeys("INDUSTRY_PRESSURE", "ISSUE_ACTIVITY", "FRAMEWORK_INDICATOR");
        assertThat(count("table_version")).isEqualTo(6);
        assertThat(jdbc.queryForObject("select count(*) from industry where energy_mode = ? and energy_source = ?",
                Integer.class, "auto", "TEST_E02")).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from energy_source_pressure where version_id = ? and source_code = ?",
                Integer.class, result.versions().get("INDUSTRY_PRESSURE"), "TEST_E02")).isEqualTo(13);
        for (var entry : previous.versions().entrySet()) {
            assertThat(jdbc.queryForObject("select active from table_version where id = ?", Boolean.class,
                    entry.getValue())).isFalse();
            assertThat(jdbc.queryForObject("select active from table_version where id = ?", Boolean.class,
                    result.versions().get(entry.getKey()))).isTrue();
        }
    }

    @Test
    void 기존_자동_발전원이_완전하면_05_없는_엑셀도_적용하고_활성_발전원_압력을_복사한다() throws Exception {
        var previous = service.apply(workbook(1), hash(1));
        var energy = rows("energy_source");
        var pressures = jdbc.queryForList("select source_code, pressure_code, level from energy_source_pressure "
                + "where version_id = ? order by source_code, pressure_code", previous.versions().get("INDUSTRY_PRESSURE"));

        var applied = service.apply(workbookWithoutEnergySheet(2, "TEST_E01"), hash(2));

        assertThat(applied.applied()).isTrue();
        assertThat(rows("energy_source")).isEqualTo(energy);
        assertThat(jdbc.queryForList("select source_code, pressure_code, level from energy_source_pressure "
                + "where version_id = ? order by source_code, pressure_code", applied.versions().get("INDUSTRY_PRESSURE")))
                .hasSize(13).isEqualTo(pressures);
        assertThat(jdbc.queryForObject("select active from table_version where id = ?", Boolean.class,
                previous.versions().get("INDUSTRY_PRESSURE"))).isFalse();
        assertThat(jdbc.queryForObject("select active from table_version where id = ?", Boolean.class,
                applied.versions().get("INDUSTRY_PRESSURE"))).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from industry where energy_mode = ? and energy_source = ?",
                Integer.class, "auto", "TEST_E01")).isEqualTo(2);
    }

    @Test
    void 발전원_마스터만_있고_활성_발전원_압력이_없으면_05_없는_적용을_거부한다() throws Exception {
        var previous = service.apply(workbook(1), hash(1));
        jdbc.update("delete from energy_source_pressure where version_id = ?", previous.versions().get("INDUSTRY_PRESSURE"));
        assertThat(count("energy_source")).isEqualTo(1);
        var validation = workbookWithoutEnergySheet(2, "TEST_E01");
        var before = snapshot();

        assertThatThrownBy(() -> service.apply(validation, hash(2)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 활성_발전원_압력에서_필요한_압력_하나만_빠져도_05_없는_적용을_거부한다() throws Exception {
        service.apply(workbook(1), hash(1));
        var previous = service.apply(workbook(2), hash(2));
        jdbc.update("delete from energy_source_pressure where version_id = ? and source_code = ? and pressure_code = ?",
                previous.versions().get("INDUSTRY_PRESSURE"), "TEST_E01", "P13");
        var validation = workbookWithoutEnergySheet(3, "TEST_E01");
        var before = snapshot();

        assertThatThrownBy(() -> service.apply(validation, hash(3)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 비활성_버전에만_발전원_압력이_남아_있으면_05_없는_적용을_거부한다() throws Exception {
        var inactive = service.apply(workbook(1), hash(1));
        var active = service.apply(workbook(2), hash(2));
        jdbc.update("delete from energy_source_pressure where version_id = ?", active.versions().get("INDUSTRY_PRESSURE"));
        assertThat(jdbc.queryForObject("select count(*) from energy_source_pressure where version_id = ?", Integer.class,
                inactive.versions().get("INDUSTRY_PRESSURE"))).isEqualTo(13);
        assertThat(jdbc.queryForObject("select active from table_version where id = ?", Boolean.class,
                inactive.versions().get("INDUSTRY_PRESSURE"))).isFalse();
        var validation = workbookWithoutEnergySheet(3, "TEST_E01");
        var before = snapshot();

        assertThatThrownBy(() -> service.apply(validation, hash(3)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 활성_버전이_여럿이어도_실제로_승계할_최신_버전의_압력이_부족하면_적용을_거부한다() throws Exception {
        var older = service.apply(workbook(1), hash(1));
        var latest = service.apply(workbook(2), hash(2));
        jdbc.update("update table_version set active = ? where id = ?", true, older.versions().get("INDUSTRY_PRESSURE"));
        jdbc.update("delete from energy_source_pressure where version_id = ? and source_code = ? and pressure_code = ?",
                latest.versions().get("INDUSTRY_PRESSURE"), "TEST_E01", "P13");
        assertThat(jdbc.queryForObject("select count(*) from table_version where kind = ? and active = ?",
                Integer.class, "INDUSTRY_PRESSURE", true)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from energy_source_pressure where version_id = ?", Integer.class,
                older.versions().get("INDUSTRY_PRESSURE"))).isEqualTo(13);
        var validation = workbookWithoutEnergySheet(3, "TEST_E01");
        var before = snapshot();

        assertThatThrownBy(() -> service.apply(validation, hash(3)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 첫_적용에_필수_규칙과_공시_지표가_없으면_빈_DB를_유지한다() {
        var before = snapshot();
        assertThatThrownBy(() -> service.apply(withoutOptionalSheets(workbook(1)), hash(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 선택_시트가_있어도_내용이_비면_기존_연결과_발전원과_공시_버전을_유지한다() {
        service.apply(workbook(1), hash(1));
        var links = rows("industry_isic");
        var isics = rows("isic");
        var indicators = rows("indicator");
        var energy = rows("energy_source");
        long indicatorVersion = jdbc.queryForObject(
                "select id from table_version where kind = 'FRAMEWORK_INDICATOR' and active", Long.class);
        var original = workbook(2);
        var d = original.data();
        var counts = new LinkedHashMap<>(original.rowCounts());
        counts.put("04_시험", 0);
        counts.put("05_시험", 0);
        counts.put("07_시험", 0);
        var unresolved = new CompanyWorkbookData(d.dataVersion(), d.refDate(), d.pressures(), d.industries(),
                List.of(), List.of(), List.of(), d.issues(), d.activities(), List.of(), d.rules());
        var before = snapshot();
        assertThat(service.apply(new WorkbookValidationResult(unresolved, counts, List.of(), List.of()), hash(2)).applied()).isFalse();
        assertThat(snapshot()).isEqualTo(before);
        var noEnergyIndustries = d.industries().stream().map(i -> new Industry(i.code(), i.name(), i.encoreRows(),
                "none", null, i.aggNote(), i.levels(), i.source())).toList();
        var data = new CompanyWorkbookData(d.dataVersion(), d.refDate(), d.pressures(), noEnergyIndustries,
                List.of(), List.of(), List.of(), d.issues(), d.activities(), List.of(), d.rules());

        var applied = service.apply(new WorkbookValidationResult(data, counts, List.of(), List.of()), hash(2));

        assertThat(applied.applied()).isTrue();
        assertThat(applied.versions()).doesNotContainKey("FRAMEWORK_INDICATOR");
        assertThat(rows("industry_isic")).isEqualTo(links);
        assertThat(rows("isic")).isEqualTo(isics);
        assertThat(rows("indicator")).isEqualTo(indicators);
        assertThat(rows("energy_source")).isEqualTo(energy);
        assertThat(count("energy_source_pressure")).isEqualTo(26);
        assertThat(count("table_version")).isEqualTo(5);
        assertThat(jdbc.queryForObject("select id from table_version where kind = 'FRAMEWORK_INDICATOR' and active",
                Long.class)).isEqualTo(indicatorVersion);
    }

    @Test
    void 검증_오류가_있는_초안은_저장하지_않는다() {
        var valid = workbook(1);
        var invalid = new WorkbookValidationResult(valid.data(), valid.rowCounts(), List.of(
                valid.data().industries().get(0).source().problem("ksic11_code", "INVALID_VALUE", "시험 오류")), List.of());
        var before = snapshot();

        assertThat(service.apply(invalid, hash(1)).applied()).isFalse();
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 데이터없음의_점수는_null이고_연관없음의_점수는_0이다() {
        var original = workbook(1);
        var d = original.data();
        var industries = new ArrayList<>(d.industries());
        var first = industries.get(0);
        var levels = new LinkedHashMap<>(first.levels());
        levels.put("P01", "ND");
        levels.put("P02", "NA");
        industries.set(0, new Industry(first.code(), first.name(), first.encoreRows(), first.energyMode(),
                first.energySource(), first.aggNote(), levels, first.source()));
        var data = new CompanyWorkbookData(d.dataVersion(), d.refDate(), d.pressures(), industries, d.isics(),
                d.industryLinks(), d.energySources(), d.issues(), d.activities(), d.indicators(), d.rules());

        var result = service.apply(new WorkbookValidationResult(data, original.rowCounts(), List.of(), List.of()), hash(1));

        assertThat(result.applied()).isTrue();
        assertThat(jdbc.queryForObject("select score from industry_pressure where industry_code = '01110' and pressure_code = 'P01'",
                java.math.BigDecimal.class)).isNull();
        assertThat(jdbc.queryForObject("select score from industry_pressure where industry_code = '01110' and pressure_code = 'P02'",
                java.math.BigDecimal.class)).isEqualByComparingTo(java.math.BigDecimal.ZERO);
    }

    @Test
    void 첫_적용에_07_지표만_빠져도_저장하지_않는다() {
        var original = workbook(1);
        var d = original.data();
        var data = new CompanyWorkbookData(d.dataVersion(), d.refDate(), d.pressures(), d.industries(), d.isics(),
                d.industryLinks(), d.energySources(), d.issues(), d.activities(), List.of(), d.rules());
        var counts = new LinkedHashMap<>(original.rowCounts());
        counts.remove("07_시험");
        var before = snapshot();

        assertThatThrownBy(() -> service.apply(new WorkbookValidationResult(data, counts, List.of(), List.of()), hash(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 같은_초안을_동시에_적용해도_한_번만_저장한다() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try {
            var tasks = new ArrayList<java.util.concurrent.Future<CompanyWorkbookApplyResult>>();
            for (int i = 0; i < 2; i++) {
                tasks.add(pool.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    return service.apply(workbook(1), hash(1));
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var first = tasks.get(0).get(30, TimeUnit.SECONDS);
            var second = tasks.get(1).get(30, TimeUnit.SECONDS);
            assertThat(List.of(first.applied(), second.applied())).containsExactlyInAnyOrder(true, false);
            assertThat(count("table_version")).isEqualTo(3);
            assertThat(count("industry_pressure")).isEqualTo(26);
            assertThat(count("issue_activity")).isEqualTo(2);
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }

    private long organization() {
        return jdbc.queryForObject("insert into organization (name, plan, contract_status) "
                + "values ('시험 기업', 'FREE', 'ACTIVE') returning id", Long.class);
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    private List<String> rows(String table) {
        return jdbc.queryForList("select row_to_json(t)::text from " + table + " t order by row_to_json(t)::text", String.class);
    }

    private Map<String, List<String>> snapshot() {
        var result = new LinkedHashMap<String, List<String>>();
        for (String table : DATA_TABLES) {
            result.put(table, rows(table));
        }
        for (String table : List.of("framework", "pressure_level", "location_level", "priority_group", "priority_matrix", "app_setting")) {
            result.put(table, rows(table));
        }
        return result;
    }

    private static String hash(int revision) {
        return String.format("%064x", revision);
    }

    private static Source source(String prefix) {
        return new Source(prefix + "_시험", 2, Map.of());
    }

    private static void assertMissingAutoEnergy(WorkbookValidationResult validation) {
        assertThat(validation.rowCounts()).containsEntry("05_시험", 1);
        assertThat(validation.data().energySources()).singleElement().satisfies(energy ->
                assertThat(energy.levels()).hasSize(13));
        assertThat(validation.ok()).isFalse();
        assertThat(validation.errors()).hasSize(2).allSatisfy(error -> {
            assertThat(error.sheet()).isEqualTo("02_시험");
            assertThat(error.column()).isEqualTo(5);
            assertThat(error.columnName()).isEqualTo("energy_source_id_auto");
            assertThat(error.code()).isEqualTo("REQUIRED_VALUE");
        });
    }

    private WorkbookValidationResult workbookWithoutEnergySheet(int revision, String energySource) throws IOException {
        var validated = parsedWorkbook(revision, energySource, null);
        assertThat(validated.errors()).isEmpty();
        assertThat(validated.ok()).isTrue();
        assertThat(validated.data().energySources()).isEmpty();
        assertThat(validated.warnings()).anyMatch(warning -> warning.code().equals("MISSING_SHEET") && warning.sheet().equals("05_"));
        return validated;
    }

    private WorkbookValidationResult parsedWorkbook(int revision, String autoEnergySource, String suppliedEnergySource) throws IOException {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var codes = workbook.createSheet("01_시험");
            row(codes, 0, "압력ID", "압력유형(국문)", "ENCORE 원본 압력명", "5대 직접요인");
            for (int i = 1; i <= 13; i++) {
                row(codes, i, String.format("P%02d", i), "시험 압력 " + i, "Test pressure " + i, "시험 동인");
            }
            String[] levels = {"매우높음", "높음", "보통", "낮음", "매우낮음", "연관없음", "데이터없음"};
            int index = 14;
            row(codes, index++, "저장 값", "ENCORE 원본", "점수");
            for (int i = 0; i < levels.length; i++) {
                row(codes, index++, levels[i], "시험", Integer.toString(Math.max(0, 5 - i)));
            }
            row(codes, index++, "값", "점수", "판정 조건");
            row(codes, index++, "높음", "3", "시험 조건");
            row(codes, index++, "보통", "2", "시험 조건");
            row(codes, index++, "낮음", "1", "시험 조건");
            row(codes, index++, "데이터없음", "0", "시험 조건");
            row(codes, index++, "압력수준 ＼ 위치 민감도", "높음(3)", "보통(2)", "낮음(1)", "데이터없음");
            for (String level : levels) {
                row(codes, index++, level, "우선 확인", "확인", "참고", "산정 불가");
            }
            var industries = workbook.createSheet("02_시험");
            var header = new ArrayList<>(List.of("ksic11_code", "ksic11_name_ko", "n_encore_rows",
                    "energy_source_mode", "energy_source_id_auto", "version", "ref_date"));
            for (int i = 1; i <= 13; i++) {
                header.add(String.format("P%02d", i));
            }
            row(industries, 0, header.toArray(String[]::new));
            int industryRow = 1;
            for (String code : List.of("01110", "35119")) {
                var values = new ArrayList<>(List.of(code, "시험 업종 " + revision, "1", "auto"));
                values.add(autoEnergySource);
                values.addAll(List.of("test-v" + revision, "2026-10-22"));
                for (int i = 1; i <= 13; i++) {
                    values.add("보통");
                }
                row(industries, industryRow++, values.toArray(String[]::new));
            }
            if (suppliedEnergySource != null) {
                var energy = workbook.createSheet("05_시험");
                var energyHeader = new ArrayList<>(List.of("energy_source_id", "energy_source_ko", "encore_activity_en"));
                var energyValues = new ArrayList<>(List.of(suppliedEnergySource, "시험 새 발전원", "Test new energy"));
                for (int i = 1; i <= 13; i++) {
                    energyHeader.add(String.format("P%02d", i));
                    energyValues.add("낮음");
                }
                row(energy, 0, energyHeader.toArray(String[]::new));
                row(energy, 1, energyValues.toArray(String[]::new));
            }
            var issues = workbook.createSheet("06_시험");
            row(issues, 0, "issue_id", "issue_name_ko", "linked_pressure_ids", "activity_id", "activity_name_ko");
            row(issues, 1, "TEST_I01", "시험 이슈 " + revision, "P01,P02", "TEST_A01", "시험 활동 " + revision);
            var indicators = workbook.createSheet("07_시험");
            row(indicators, 0, "framework", "indicator_id", "evidence_id", "evidence_name_ko", "evidence_class", "input_type");
            row(indicators, 1, "TNFD", "Strategy A", "TEST_EVID01", "시험 근거 " + revision, "기업입력", "text");
            workbook.write(output);
            return validator.validate(new ByteArrayInputStream(output.toByteArray()));
        }
    }

    private static void row(Sheet sheet, int index, String... values) {
        var row = sheet.createRow(index);
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null) {
                row.createCell(i).setCellValue(values[i]);
            }
        }
    }

    private static WorkbookValidationResult workbook(int revision) {
        var levels = new LinkedHashMap<String, String>();
        var pressures = new ArrayList<Pressure>();
        for (int i = 1; i <= 13; i++) {
            String code = String.format("P%02d", i);
            levels.put(code, "M");
            pressures.add(new Pressure(code, "시험 압력 " + i, "Test pressure " + i, "시험 동인", source("01")));
        }
        var score = Map.of("VH", 5, "H", 4, "M", 3, "L", 2, "VL", 1, "NA", 0, "ND", 0);
        var location = Map.of("HIGH", 3, "MID", 2, "LOW", 1, "ND", 0);
        var matrix = new LinkedHashMap<String, Map<String, String>>();
        for (String level : score.keySet()) {
            matrix.put(level, Map.of("HIGH", "FIRST", "MID", "CHECK", "LOW", "REFERENCE", "ND", "INCALCULABLE"));
        }
        var data = new CompanyWorkbookData("test-v" + revision, LocalDate.of(2026, 10, 22), pressures,
                List.of(new Industry("01110", "시험 업종 " + revision, 2, "auto", "TEST_E01", null, levels, source("02")),
                        new Industry("35119", "시험 발전업", 1, "auto", "TEST_E01", null, levels, source("02"))),
                List.of(new Isic("0111", "시험 국제 업종 " + revision, "Test ISIC " + revision, source("04")),
                        new Isic("0112", "시험 국제 업종 2", "Test ISIC two", source("04"))),
                List.of(link("01110", "0111", revision), link("01110", "0112", revision), link("35119", "0111", revision)),
                List.of(new EnergySource("TEST_E01", "시험 발전원", "Test energy", 1, levels, source("05"))),
                List.of(new Issue("TEST_I01", "시험 이슈 " + revision, List.of("P01", "P02"), "시험 위치", 1, source("06"))),
                List.of(activity("TEST_A01", revision), activity("TEST_A02", revision)),
                List.of(indicator("TNFD", "TEST_EVID01", revision), indicator("GRI101", "TEST_EVID02", revision)),
                new Rules(score, location, matrix));
        var validated = CompanyWorkbookValidator.validate(new WorkbookValidationResult(data,
                Map.of("01_시험", 13, "02_시험", 2, "04_시험", 3, "05_시험", 1, "06_시험", 2, "07_시험", 2), List.of(), List.of()));
        assertThat(validated.ok()).isTrue();
        return validated;
    }

    private static IndustryLink link(String ksic, String isic, int revision) {
        return new IndustryLink(ksic, isic, "class", "test-row", "test-v" + revision,
                LocalDate.of(2026, 10, 22), source("04"));
    }

    private static Activity activity(String code, int revision) {
        return new Activity(code, "TEST_I01", "시험 그룹", "시험 활동 " + revision, "복원", null, null,
                "보통", "높음", null, null, source("06"));
    }

    private static Indicator indicator(String framework, String code, int revision) {
        return new Indicator(framework, code, "시험 근거 " + revision, "Test disclosure", null, null, null,
                "L", "CORP_INPUT", "시험 입력", "text", "MVP", null, null, 1, source("07"));
    }

    private static WorkbookValidationResult withoutOptionalSheets(WorkbookValidationResult input) {
        var d = input.data();
        var data = new CompanyWorkbookData(d.dataVersion(), d.refDate(), List.of(), d.industries(), List.of(),
                List.of(), List.of(), d.issues(), d.activities(), List.of(), Rules.empty());
        return CompanyWorkbookValidator.validate(new WorkbookValidationResult(data,
                Map.of("02_시험", 2, "06_시험", 2), List.of(), List.of()));
    }
}
