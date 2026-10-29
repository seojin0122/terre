package kr.terre.domain.reference.application;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import kr.terre.domain.reference.infrastructure.workbook.CompanyIndustryMappingFixtures;
import kr.terre.domain.reference.infrastructure.workbook.CompanyIndustryMappingFixtures.MappingRow;
import kr.terre.domain.reference.model.CompanyIndustryMappingReader;
import kr.terre.domain.reference.model.IndustryMappingWorkbook;
import kr.terre.domain.reference.presentation.IndustryDetails;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 합성 엑셀만 읽고 클래스 전용 스키마에서 후보 보존과 실제 적용 원자성을 확인한다. */
@Tag("integration")
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CompanyIndustryMappingIntegrationTest {
    private static final String SCHEMA = "mapping107_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final String[] DATA_TABLES = {"assessment", "site", "org_framework", "member", "organization", "indicator",
            "industry_pressure", "energy_source_pressure", "issue_activity", "table_version", "industry_isic",
            "isic", "industry", "activity_type", "issue_type", "energy_source", "pressure_type", "data_source"};

    @Autowired ApplyCompanyWorkbookService service;
    @Autowired ValidateCompanyWorkbookService legacyReader;
    @Autowired CompanyIndustryMappingReader mappingReader;
    @Autowired IndustryQueryService queries;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void isolatedSchema(DynamicPropertyRegistry properties) {
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        properties.add("spring.datasource.hikari.connection-init-sql", () -> "SET search_path TO " + SCHEMA + ", public");
        properties.add("terre.company-dir", () -> "./build/" + SCHEMA + "/no-company-files");
        properties.add("terre.company-mapping-file", () -> "");
    }

    @BeforeEach
    void prepareOnlyOurSchema() throws Exception {
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        var tables = Arrays.stream(DATA_TABLES).map(table -> SCHEMA + "." + table).toList();
        jdbc.execute("TRUNCATE TABLE " + String.join(", ", tables) + " RESTART IDENTITY CASCADE");
        byte[] original = CompanyIndustryMappingFixtures.legacy(1);
        var input = legacyReader.validate(new ByteArrayInputStream(original));
        assertThat(input.ok()).isTrue();
        assertThat(service.apply(input, hash(original)).applied()).isTrue();
    }

    @AfterAll
    void dropOnlyOurSchema() {
        assertThat(SCHEMA).matches("mapping107_it_[a-f0-9]{32}");
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3, 19})
    void 복수_후보를_전부_저장하고_재조회해도_확정하지_않는다(int size) throws Exception {
        byte[] original = CompanyIndustryMappingFixtures.mapping(size, false, false);
        var parsed = read(original);

        assertThat(service.applyMapping(parsed, hash(original)).applied()).isTrue();

        var expected = CompanyIndustryMappingFixtures.rows(size, false, false).stream()
                .filter(row -> row.ksic().equals("01110")).map(MappingRow::isic5).sorted().toList();
        assertThat(codes("01110")).containsExactlyElementsOf(expected);
        var response = details("01110");
        assertThat(response.candidates()).extracting(IndustryDetails.Candidate::code).containsExactlyElementsOf(expected);
        assertThat(response.mappingStatus().name()).isEqualTo("REQUIRES_ACTIVITY_DETAIL");
        assertThat(response.mappedCode()).isNull();
        assertThat(response.requiresActivityDetail()).isTrue();
        assertThat(response.isicRevision()).isEqualTo(5);
        assertThat(details("35119").mappedCode()).isEqualTo("9901");
        assertThat(jdbc.queryForObject("select count(*) from industry_isic l join isic i on i.code=l.isic_code where i.revision <> 5", Integer.class)).isZero();
    }

    @Test
    void 다른_중간_경로가_같은_후보에_도달하면_후보는_하나이고_경로는_모두_남는다() throws Exception {
        byte[] original = CompanyIndustryMappingFixtures.mapping(1, true, false);
        var parsed = read(original);
        assertThat(parsed.paths()).hasSize(3);
        assertThat(parsed.links()).hasSize(2);

        service.applyMapping(parsed, hash(original));

        assertThat(codes("01110")).containsExactly("9001");
        assertThat(details("01110").mappedCode()).isEqualTo("9001");
        assertThat(details("01110").requiresActivityDetail()).isFalse();
        assertThat(jdbc.queryForObject("select jsonb_array_length(metadata->'source_paths') from table_version where kind='INDUSTRY_MAPPING' order by id desc limit 1", Integer.class)).isEqualTo(3);
    }

    @Test
    void 원본_행_순서를_뒤집어도_후보_집합과_미확정_상태가_같다() throws Exception {
        byte[] first = CompanyIndustryMappingFixtures.mapping(19, true, false);
        service.applyMapping(read(first), hash(first));
        var before = details("01110");

        byte[] reversed = CompanyIndustryMappingFixtures.mapping(19, true, true);
        service.applyMapping(read(reversed), hash(reversed));

        assertThat(details("01110")).isEqualTo(before);
        assertThat(codes("01110")).hasSize(19);
    }

    @Test
    void 같은_파일을_재적용하면_후보와_적용_이력이_중복되지_않는다() throws Exception {
        byte[] original = CompanyIndustryMappingFixtures.mapping(3, true, false);
        var parsed = read(original);
        service.applyMapping(parsed, hash(original));
        var before = snapshot();

        var repeated = service.applyMapping(parsed, hash(original));

        assertThat(repeated.applied()).isFalse();
        assertThat(snapshot()).isEqualTo(before);
        assertThat(count("table_version", "kind='INDUSTRY_MAPPING'")).isEqualTo(1);
    }

    @Test
    void 단일에서_복수로_바뀌면_자동_확정을_해제하고_다시_단일일_때만_확정한다() throws Exception {
        byte[] single = CompanyIndustryMappingFixtures.mapping(1, false, false);
        service.applyMapping(read(single), hash(single));
        assertThat(details("01110").mappedCode()).isEqualTo("9001");

        byte[] multiple = CompanyIndustryMappingFixtures.mapping(3, false, false);
        service.applyMapping(read(multiple), hash(multiple));
        assertThat(details("01110").mappedCode()).isNull();
        assertThat(details("01110").requiresActivityDetail()).isTrue();
        assertThat(codes("01110")).containsExactly("9001", "9002", "9003");

        byte[] changedSingle = CompanyIndustryMappingFixtures.mapping(List.of(
                new MappingRow("01110", "0111", "9019", "ISIC5 9019", false),
                new MappingRow("35119", "0111", "9901", "ISIC5 9901", false)));
        service.applyMapping(read(changedSingle), hash(changedSingle));
        assertThat(details("01110").mappedCode()).isEqualTo("9019");
        assertThat(codes("01110")).containsExactly("9019");
    }

    @Test
    void 매핑_교체는_압력_발전원_사업장_진단과_기존_활성_버전을_변경하지_않는다() throws Exception {
        long org = jdbc.queryForObject("insert into organization(name,plan,contract_status) values('시험 기업','FREE','ACTIVE') returning id", Long.class);
        long site = jdbc.queryForObject("insert into site(org_id,name,geom,industry_code) values(?,'시험 사업장',ST_SetSRID(ST_MakePoint(127,37),4326),'01110') returning id", Long.class, org);
        String activeVersions = jdbc.queryForObject("select jsonb_object_agg(kind,id)::text from table_version where active", String.class);
        jdbc.update("""
                insert into assessment(site_id,table_versions,radius_m,summary,input,spatial,site_input_revision,result_snapshot)
                values(?,?::jsonb,ARRAY[500],'{}'::jsonb,?::jsonb,'{}'::jsonb,0,?::jsonb)
                """, site, activeVersions, "{\"industryCode\":\"01110\",\"isicCodes\":[\"0111\",\"0112\"]}", "{\"fixed\":true}");
        var preserved = preservedSnapshot();
        String oldIsics = jsonRows("isic");
        String oldLinks = jsonRows("industry_isic");

        byte[] original = CompanyIndustryMappingFixtures.mapping(3, true, false);
        service.applyMapping(read(original), hash(original));

        assertThat(preservedSnapshot()).isEqualTo(preserved);
        assertThat(jdbc.queryForObject("select metadata->'isic4_basis'->'isics' = ?::jsonb from table_version where kind='INDUSTRY_MAPPING'", Boolean.class, oldIsics)).isTrue();
        assertThat(jdbc.queryForObject("select metadata->'isic4_basis'->'links' = ?::jsonb from table_version where kind='INDUSTRY_MAPPING'", Boolean.class, oldLinks)).isTrue();
        assertThat(jdbc.queryForObject("select metadata::text from table_version where kind='INDUSTRY_MAPPING'", String.class))
                .contains("KSIC Rev.11", "2024-07-01", "ISIC Rev.5", "2025-01-17", "Terre 2.0", "fixture-encore-first", "fixture-encore-second");
        assertThat(count("table_version", "kind='INDUSTRY_MAPPING' and active")).isZero();
    }

    @Test
    void 후속_매핑_갱신에도_최초_ISIC4_ENCORE_근거가_그대로_남는다() throws Exception {
        byte[] first = CompanyIndustryMappingFixtures.mapping(2, false, false);
        service.applyMapping(read(first), hash(first));
        String basis = jdbc.queryForObject("select (metadata->'isic4_basis')::text from table_version where kind='INDUSTRY_MAPPING'", String.class);

        byte[] next = CompanyIndustryMappingFixtures.mapping(3, true, false);
        service.applyMapping(read(next), hash(next));

        assertThat(jdbc.queryForObject("select (metadata->'isic4_basis')::text from table_version where kind='INDUSTRY_MAPPING' order by id desc limit 1", String.class)).isEqualTo(basis);
        assertThat(basis).contains("fixture-encore-first", "fixture-encore-second", "fixture-encore-energy");
    }

    @Test
    void 숫자가_같은_ISIC5로_교체해도_이전_ISIC4_한글명이_남지_않는다() throws Exception {
        byte[] original = CompanyIndustryMappingFixtures.mapping(List.of(
                new MappingRow("01110", "0111", "0111", "ISIC5 new title", false),
                new MappingRow("35119", "0111", "9901", "ISIC5 9901", false)));

        service.applyMapping(read(original), hash(original));

        assertThat(jdbc.queryForObject("select name_ko from isic where code='0111'", String.class)).isNull();
        assertThat(jdbc.queryForObject("select name_en from isic where code='0111'", String.class)).isEqualTo("ISIC5 new title");
        assertThat(details("01110").candidates()).singleElement().satisfies(candidate ->
                assertThat(candidate.title()).isEqualTo("ISIC5 new title"));
    }


    @Test
    void 같은_ISIC4를_공유하는_대상밖_업종의_근거가_바뀔_수_있으면_전체_적용을_거절한다() throws Exception {
        jdbc.update("insert into industry(code,name,scheme) values('BASIC01','대상 밖 시험 업종','BASIC')");
        jdbc.update("""
                insert into industry_isic(industry_code,isic_code,encore_match,encore_row_id)
                values('BASIC01','0111','class','outside-encore-row')
                """);
        byte[] original = CompanyIndustryMappingFixtures.mapping(List.of(
                new MappingRow("01110", "0111", "0111", "ISIC5 new title", false),
                new MappingRow("35119", "0111", "9901", "ISIC5 9901", false)));
        var parsed = read(original);
        var before = snapshot();

        assertThatThrownBy(() -> service.applyMapping(parsed, hash(original))).isInstanceOf(RuntimeException.class);

        assertThat(snapshot()).isEqualTo(before);
        assertThat(jdbc.queryForObject("select revision from isic where code='0111'", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("select encore_row_id from industry_isic where industry_code='BASIC01'", String.class))
                .isEqualTo("outside-encore-row");
    }

    @Test
    void 입력의_KSIC가_빠졌거나_미등록이면_전체_적용을_거절한다() throws Exception {
        var before = snapshot();
        for (var invalidRows : List.of(
                List.of(new MappingRow("01110", "0111", "9001", "ISIC5 9001", false)),
                List.of(new MappingRow("01110", "0111", "9001", "ISIC5 9001", false),
                        new MappingRow("99999", "0111", "9901", "ISIC5 9901", false)))) {
            byte[] original = CompanyIndustryMappingFixtures.mapping(invalidRows);
            var parsed = read(original);
            assertThatThrownBy(() -> service.applyMapping(parsed, hash(original))).isInstanceOf(RuntimeException.class);
            assertThat(snapshot()).isEqualTo(before);
        }
    }

    @Test
    void 원본의_복수_확인_표시가_후보수와_다르면_DB를_변경하지_않는다() throws Exception {
        var rows = new ArrayList<>(CompanyIndustryMappingFixtures.rows(2, false, false));
        rows.set(0, new MappingRow("01110", "0111", "9001", "ISIC5 9001", false));
        byte[] original = CompanyIndustryMappingFixtures.mapping(rows);
        var parsed = mappingReader.read(new ByteArrayInputStream(original));
        assertThat(parsed.ok()).isFalse();
        var before = snapshot();

        assertThat(service.applyMapping(parsed, hash(original)).applied()).isFalse();

        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void 연결_저장_중간에_DB가_실패하면_명칭_연결_이력_모두_롤백한다() throws Exception {
        byte[] original = CompanyIndustryMappingFixtures.mapping(3, false, false);
        var parsed = read(original);
        var before = snapshot();
        jdbc.execute("CREATE FUNCTION mapping107_abort() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION '시험용 연결 저장 실패'; END $$");
        jdbc.execute("CREATE TRIGGER mapping107_abort BEFORE INSERT ON industry_isic FOR EACH ROW EXECUTE FUNCTION mapping107_abort()");
        try {
            assertThatThrownBy(() -> service.applyMapping(parsed, hash(original))).isInstanceOf(RuntimeException.class);
            assertThat(snapshot()).isEqualTo(before);
        } finally {
            jdbc.execute("DROP TRIGGER mapping107_abort ON industry_isic");
            jdbc.execute("DROP FUNCTION mapping107_abort()");
        }
    }

    @Test
    void 기존_대조표를_다시_적용해도_ISIC5_연결을_ISIC4로_덮어쓰지_않는다() throws Exception {
        byte[] official = CompanyIndustryMappingFixtures.mapping(3, false, false);
        service.applyMapping(read(official), hash(official));
        var mappings = details("01110");
        var links = rows("industry_isic");
        var isics = rows("isic");

        byte[] same = CompanyIndustryMappingFixtures.legacy(1);
        service.apply(legacyReader.validate(new ByteArrayInputStream(same)), hash(same));
        byte[] changed = CompanyIndustryMappingFixtures.legacy(2);
        service.apply(legacyReader.validate(new ByteArrayInputStream(changed)), hash(changed));

        assertThat(rows("industry_isic")).isEqualTo(links);
        assertThat(rows("isic")).isEqualTo(isics);
        assertThat(details("01110")).isEqualTo(mappings);
        assertThat(count("table_version", "kind='INDUSTRY_MAPPING'")).isEqualTo(1);
    }

    @Test
    void 같은_매핑을_동시에_적용해도_한_번만_저장한다() throws Exception {
        byte[] original = CompanyIndustryMappingFixtures.mapping(19, true, false);
        var parsed = read(original);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var task = (java.util.concurrent.Callable<Boolean>) () -> {
                ready.countDown();
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return service.applyMapping(parsed, hash(original)).applied();
            };
            var first = pool.submit(task);
            var second = pool.submit(task);
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(count("table_version", "kind='INDUSTRY_MAPPING'")).isEqualTo(1);
            assertThat(codes("01110")).hasSize(19);
        } finally {
            pool.shutdownNow();
        }
    }

    private IndustryMappingWorkbook read(byte[] bytes) {
        var parsed = mappingReader.read(new ByteArrayInputStream(bytes));
        assertThat(parsed.ok()).isTrue();
        return parsed;
    }

    private IndustryDetails details(String code) {
        return IndustryDetails.from(queries.search(code).stream().filter(industry -> industry.code().equals(code)).findFirst().orElseThrow());
    }

    private List<String> codes(String ksic) {
        return jdbc.queryForList("select isic_code from industry_isic where industry_code=? order by isic_code", String.class, ksic);
    }

    private int count(String table, String where) {
        return jdbc.queryForObject("select count(*) from " + table + " where " + where, Integer.class);
    }

    private List<String> rows(String table) {
        return jdbc.queryForList("select row_to_json(t)::text from " + table + " t order by row_to_json(t)::text", String.class);
    }

    private String jsonRows(String table) {
        return jdbc.queryForObject("select coalesce(jsonb_agg(to_jsonb(t) order by row_to_json(t)::text), '[]'::jsonb)::text from " + table + " t", String.class);
    }

    private Map<String, List<String>> snapshot() {
        var result = new LinkedHashMap<String, List<String>>();
        for (String table : DATA_TABLES) result.put(table, rows(table));
        return result;
    }

    private Map<String, List<String>> preservedSnapshot() {
        var result = new LinkedHashMap<String, List<String>>();
        for (String table : List.of("industry", "industry_pressure", "energy_source", "energy_source_pressure",
                "pressure_type", "pressure_level", "priority_matrix", "issue_activity", "indicator", "site", "assessment", "data_source")) {
            result.put(table, rows(table));
        }
        result.put("pressure_versions", jdbc.queryForList("select row_to_json(t)::text from table_version t where kind <> 'INDUSTRY_MAPPING' order by id", String.class));
        return result;
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
