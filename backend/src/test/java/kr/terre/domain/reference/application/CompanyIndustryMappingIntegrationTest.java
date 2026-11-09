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
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.reference.infrastructure.workbook.CompanyIndustryMappingFixtures;
import kr.terre.domain.reference.infrastructure.workbook.CompanyIndustryMappingFixtures.LegacyLinks;
import kr.terre.domain.reference.infrastructure.workbook.CompanyIndustryMappingFixtures.MappingRow;
import kr.terre.domain.reference.model.CompanyIndustryMappingReader;
import kr.terre.domain.reference.model.IndustryMappingWorkbook;
import kr.terre.domain.reference.presentation.IndustryDetails;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 합성 엑셀만 읽고 클래스 전용 스키마에서 후보 보존과 실제 적용 원자성을 확인한다. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CompanyIndustryMappingIntegrationTest {
    private static final String SCHEMA = "mapping107_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final String[] DATA_TABLES = {"report_snapshot", "assessment", "site", "org_framework", "member", "organization", "indicator",
            "industry_pressure", "energy_source_pressure", "issue_activity", "table_version", "industry_isic",
            "isic", "industry", "activity_type", "issue_type", "energy_source", "pressure_type", "data_source"};

    @Autowired ApplyCompanyWorkbookService service;
    @Autowired ValidateCompanyWorkbookService legacyReader;
    @Autowired CompanyIndustryMappingReader mappingReader;
    @Autowired IndustryQueryService queries;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired PlatformTransactionManager transactions;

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

        assertThat(details("01110")).usingRecursiveComparison().ignoringFields("industryMapping.provenance").isEqualTo(before);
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
        for (String format : List.of("PDF", "XLSX")) {
            jdbc.update("""
                    insert into report_snapshot(org_id,framework_code,format,status,data,site_id)
                    select ?,code,?,'DONE',?::jsonb,? from framework order by code limit 1
                    """, org, format, "{\"industry\":{\"isicCodes\":\"0111, 0112\"},\"fixed\":true}", site);
        }
        assertThat(jdbc.queryForObject("select count(*) from report_snapshot where site_id=?", Integer.class, site)).isEqualTo(2);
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
        assertThat(count("table_version", "kind='INDUSTRY_MAPPING' and active")).isEqualTo(1);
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
    void 후속_압력_버전의_ENCORE_근거를_저장하고_없는_시트와_빈_시트에는_승계한다() throws Exception {
        long originalPressure = activePressureId();
        String originalBasis = currentIsic4Basis();
        byte[] official = CompanyIndustryMappingFixtures.mapping(3, false, false);
        service.applyMapping(read(official), hash(official));
        var candidates = details("01110");
        var isics = rows("isic");
        var links = rows("industry_isic");

        byte[] changed = CompanyIndustryMappingFixtures.updatedLegacy(2, LegacyLinks.PRESENT);
        long updatedPressure = applyLegacy(changed);

        assertThat(jdbc.queryForObject("""
                select level from industry_pressure
                where version_id=? and industry_code='01110' and pressure_code='P01'
                """, String.class, updatedPressure)).isEqualTo("H");
        assertPressureBasis(updatedPressure, updatedBasis());
        assertPressureBasis(originalPressure, originalBasis);
        var beforeRepeat = snapshot();
        assertThat(service.apply(legacyReader.validate(new ByteArrayInputStream(changed)), hash(changed)).applied()).isFalse();
        assertThat(snapshot()).isEqualTo(beforeRepeat);

        for (var next : List.of(
                CompanyIndustryMappingFixtures.updatedLegacy(3, LegacyLinks.ABSENT),
                CompanyIndustryMappingFixtures.updatedLegacy(4, LegacyLinks.EMPTY))) {
            assertPressureBasis(applyLegacy(next), updatedBasis());
        }

        assertThat(rows("isic")).isEqualTo(isics);
        assertThat(rows("industry_isic")).isEqualTo(links);
        assertThat(details("01110").industryMapping()).isEqualTo(candidates.industryMapping());
        assertThat(details("01110").isicNames()).isEqualTo("갱신 국제 업종 0111 v2, 갱신 국제 업종 0112 v2");
        assertThat(details("01110").mappedCode()).isNull();
        assertMappingBasis(originalBasis);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 구_압력_이력이_비었으면_전환_전_DB나_전환_당시_보관_근거로_승계한다(boolean officialApplied) throws Exception {
        String originalBasis = currentIsic4Basis();
        if (officialApplied) {
            byte[] official = CompanyIndustryMappingFixtures.mapping(3, false, false);
            service.applyMapping(read(official), hash(official));
        }
        jdbc.update("update table_version set metadata='{}'::jsonb where kind='INDUSTRY_PRESSURE'");
        var isics = rows("isic");
        var links = rows("industry_isic");

        long inherited = applyLegacy(CompanyIndustryMappingFixtures.updatedLegacy(3, LegacyLinks.ABSENT));

        assertPressureBasis(inherited, originalBasis);
        assertThat(rows("isic")).isEqualTo(isics);
        assertThat(rows("industry_isic")).isEqualTo(links);
        if (officialApplied) assertMappingBasis(originalBasis);
    }

    @Test
    void 공식_전환_후_유실된_새_압력_근거를_최초_근거로_추측해_승계하지_않는다() throws Exception {
        String originalBasis = currentIsic4Basis();
        byte[] official = CompanyIndustryMappingFixtures.mapping(3, false, false);
        service.applyMapping(read(official), hash(official));
        long unknownPressure = applyLegacy(CompanyIndustryMappingFixtures.updatedLegacy(2, LegacyLinks.PRESENT));
        jdbc.update("update table_version set metadata='{}'::jsonb where id=?", unknownPressure);
        var before = snapshot();
        byte[] withoutLinks = CompanyIndustryMappingFixtures.updatedLegacy(3, LegacyLinks.ABSENT);
        var parsed = legacyReader.validate(new ByteArrayInputStream(withoutLinks));
        assertThat(parsed.ok()).isTrue();

        assertThatThrownBy(() -> service.apply(parsed, hash(withoutLinks))).isInstanceOf(RuntimeException.class);

        assertThat(snapshot()).isEqualTo(before);
        assertThat(activePressureId()).isEqualTo(unknownPressure);
        assertMappingBasis(originalBasis);
        assertThat(details("01110").mappedCode()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 근거_이력_저장_뒤_실패하면_전체를_원복하고_재실행만_한_번_적용한다(boolean officialApplied) throws Exception {
        String originalBasis = currentIsic4Basis();
        if (officialApplied) {
            byte[] official = CompanyIndustryMappingFixtures.mapping(3, false, false);
            service.applyMapping(read(official), hash(official));
        }
        var before = snapshot();
        var currentCandidates = details("01110");
        byte[] changed = CompanyIndustryMappingFixtures.updatedLegacy(2, LegacyLinks.PRESENT);
        var parsed = legacyReader.validate(new ByteArrayInputStream(changed));
        assertThat(parsed.ok()).isTrue();
        jdbc.execute("""
                CREATE FUNCTION mapping107_basis_abort() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NOT EXISTS (SELECT 1 FROM table_version WHERE kind='INDUSTRY_PRESSURE'
                                   AND data_version='legacy-v2' AND metadata ? 'isic4_basis') THEN
                        RAISE EXCEPTION 'expected-basis-not-saved';
                    END IF;
                    RAISE EXCEPTION 'failure-after-basis-history';
                END $$
                """);
        jdbc.execute("CREATE TRIGGER mapping107_basis_abort BEFORE INSERT ON issue_activity FOR EACH ROW EXECUTE FUNCTION mapping107_basis_abort()");
        try {
            assertThatThrownBy(() -> service.apply(parsed, hash(changed)))
                    .hasStackTraceContaining("failure-after-basis-history");
            assertThat(snapshot()).isEqualTo(before);
        } finally {
            jdbc.execute("DROP TRIGGER mapping107_basis_abort ON issue_activity");
            jdbc.execute("DROP FUNCTION mapping107_basis_abort()");
        }

        assertPressureBasis(applyLegacy(changed), updatedBasis());
        var afterSuccess = snapshot();
        assertThat(service.apply(parsed, hash(changed)).applied()).isFalse();
        assertThat(snapshot()).isEqualTo(afterSuccess);
        if (officialApplied) {
            assertThat(details("01110").industryMapping()).isEqualTo(currentCandidates.industryMapping());
            assertMappingBasis(originalBasis);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"01110", "35119"})
    void 조회와_사업장_재진입에서_압력_근거와_현재_후보_출처를_분리한다(String ksic) throws Exception {
        long org = jdbc.queryForObject("insert into organization(name,plan,contract_status) values('조회 계약 시험 기업','FREE','ACTIVE') returning id", Long.class);
        var token = actor(org);
        long site = createSite(ksic, token, null);
        long inputRevision = jdbc.queryForObject("select input_revision from site where id=?", Long.class, site);

        byte[] first = CompanyIndustryMappingFixtures.mapping(List.of(
                new MappingRow("01110", "0111", "9001", "First ISIC5 9001", false),
                new MappingRow("35119", "0111", "9901", "First ISIC5 9901", true),
                new MappingRow("35119", "0111", "9902", "First ISIC5 9902", true)));
        long firstVersion = service.applyMapping(read(first), hash(first)).versions().get("INDUSTRY_MAPPING");
        labelMapping(firstVersion, "A");
        var firstMapping = assertQueryAndSiteContracts(ksic, site, token, legacyNames(ksic),
                ksic.equals("01110") ? List.of("9001") : List.of("9901", "9902"));
        assertProvenance(firstMapping, firstVersion, "A", hash(first));

        // 검색 후 선택·저장한 응답도 두 분류를 동시에 보존한다.
        long selectedSite = createSite(ksic, token, firstMapping);
        assertQueryAndSiteContracts(ksic, selectedSite, token, legacyNames(ksic),
                ksic.equals("01110") ? List.of("9001") : List.of("9901", "9902"));
        var preserved = preservedSnapshot();

        byte[] next = CompanyIndustryMappingFixtures.mapping(List.of(
                new MappingRow("01110", "0111", "9011", "Second ISIC5 9011", true),
                new MappingRow("01110", "0112", "9012", "Second ISIC5 9012", true),
                new MappingRow("35119", "0111", "9911", "Second ISIC5 9911", false)));
        long nextVersion = service.applyMapping(read(next), hash(next)).versions().get("INDUSTRY_MAPPING");
        labelMapping(nextVersion, "B");
        assertThat(nextVersion).isNotEqualTo(firstVersion);
        assertThat(preservedSnapshot()).isEqualTo(preserved);
        var expectedCandidates = ksic.equals("01110") ? List.of("9011", "9012") : List.of("9911");
        var nextMapping = assertQueryAndSiteContracts(ksic, site, token, legacyNames(ksic), expectedCandidates);
        assertProvenance(nextMapping, nextVersion, "B", hash(next));
        JsonNode updated = json.readTree(mvc.perform(put("/api/v1/sites/{id}", site)
                .with(authentication(token)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"수정된 합성 사업장\",\"lat\":37.5,\"lng\":127.0,\"industryCode\":\"" + ksic + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(updated.path("industryMapping")).isEqualTo(nextMapping);
        if (ksic.equals("01110")) {
            assertKeywordContract("Legacy second 1", token, "기존 첫 국제 업종, 기존 둘째 국제 업종", nextMapping);
            assertKeywordContract("기존 둘째 국제 업종", token, "기존 첫 국제 업종, 기존 둘째 국제 업종", nextMapping);
            assertKeywordContract("Second ISIC5 9011", token, "기존 첫 국제 업종, 기존 둘째 국제 업종", nextMapping);
        }

        assertThat(service.applyMapping(read(next), hash(next)).applied()).isFalse();
        assertThat(assertQueryAndSiteContracts(ksic, site, token, legacyNames(ksic), expectedCandidates)).isEqualTo(nextMapping);
        assertThat(count("table_version", "kind='INDUSTRY_MAPPING'")).isEqualTo(2);

        var sites = rows("site");
        applyLegacy(CompanyIndustryMappingFixtures.updatedLegacy(2, LegacyLinks.PRESENT));
        String updatedNames = ksic.equals("01110")
                ? "갱신 국제 업종 0111 v2, 갱신 국제 업종 0112 v2" : "갱신 국제 업종 0111 v2";
        assertThat(assertQueryAndSiteContracts(ksic, site, token, updatedNames, expectedCandidates)).isEqualTo(nextMapping);
        if (ksic.equals("01110")) {
            assertKeywordContract("Updated ISIC4 0112 v2", token, updatedNames, nextMapping);
            JsonNode outdated = json.readTree(mvc.perform(get("/api/v1/reference/industries")
                    .param("q", "Legacy second 1").with(authentication(token))).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            assertThat(outdated.isEmpty()).isTrue();
        }
        assertThat(rows("site")).isEqualTo(sites);
        assertThat(jdbc.queryForObject("select input_revision from site where id=?", Long.class, site)).isEqualTo(inputRevision);
    }

    @Test
    void 외부_RC와_RR_트랜잭션에서도_매핑_세대가_호출_단위로_일치한다() throws Exception {
        byte[] first = CompanyIndustryMappingFixtures.mapping(List.of(
                new MappingRow("01110", "0111", "9001", "First ISIC5", false),
                new MappingRow("35119", "0111", "9901", "First other ISIC5", false)));
        byte[] second = CompanyIndustryMappingFixtures.mapping(List.of(
                new MappingRow("01110", "0111", "9002", "Second ISIC5", false),
                new MappingRow("35119", "0111", "9902", "Second other ISIC5", false)));
        byte[] third = CompanyIndustryMappingFixtures.mapping(List.of(
                new MappingRow("01110", "0111", "9003", "Third ISIC5", false),
                new MappingRow("35119", "0111", "9903", "Third other ISIC5", false)));
        assertThat(service.applyMapping(read(first), hash(first)).applied()).isTrue();
        var secondBook = read(second);
        var thirdBook = read(third);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var rc = new TransactionTemplate(transactions);
            rc.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            rc.execute(status -> {
                var before = queries.classificationOf("01110").orElseThrow();
                assertThat(before.industryMapping().candidates()).extracting(IndustryClassificationView.Candidate::code)
                        .containsExactly("9001");
                try {
                    assertThat(pool.submit(() -> service.applyMapping(secondBook, hash(second))).get(30, TimeUnit.SECONDS)
                            .applied()).isTrue();
                } catch (Exception ex) { throw new IllegalStateException(ex); }
                var after = queries.classificationOf("01110").orElseThrow();
                assertThat(after.industryMapping().candidates()).extracting(IndustryClassificationView.Candidate::code)
                        .containsExactly("9002");
                assertThat(after.industryMapping().provenance().versionId())
                        .isNotEqualTo(before.industryMapping().provenance().versionId());
                assertThat(after.pressureIsics()).isEqualTo(before.pressureIsics());
                return null;
            });
            var rr = new TransactionTemplate(transactions);
            rr.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            rr.execute(status -> {
                var before = queries.classificationOf("01110").orElseThrow();
                try {
                    assertThat(pool.submit(() -> service.applyMapping(thirdBook, hash(third))).get(30, TimeUnit.SECONDS)
                            .applied()).isTrue();
                } catch (Exception ex) { throw new IllegalStateException(ex); }
                assertThat(queries.classificationOf("01110").orElseThrow()).isEqualTo(before);
                return null;
            });
            assertThat(queries.classificationOf("01110").orElseThrow().industryMapping().candidates())
                    .extracting(IndustryClassificationView.Candidate::code).containsExactly("9003");
        } finally {
            pool.shutdownNow();
        }
    }

    private JsonNode assertQueryAndSiteContracts(String ksic, long site, ActorAuthenticationToken token,
                                                String pressureNames, List<String> candidates) throws Exception {
        JsonNode search = json.readTree(mvc.perform(get("/api/v1/reference/industries").param("q", ksic)
                .with(authentication(token))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(search.size()).isEqualTo(1);
        JsonNode detail = json.readTree(mvc.perform(get("/api/v1/reference/industries/{code}", ksic)
                .with(authentication(token))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode saved = json.readTree(mvc.perform(get("/api/v1/sites/{id}", site)
                .with(authentication(token))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode listed = json.readTree(mvc.perform(get("/api/v1/sites").with(authentication(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode listSite = null;
        for (JsonNode item : listed) if (item.path("id").asLong() == site) listSite = item;
        assertThat(listSite).isNotNull();
        JsonNode mapping = detail.path("industryMapping");
        assertThat(mapping.isObject()).isTrue();
        List<String> actualCodes = new ArrayList<>();
        for (JsonNode item : mapping.path("candidates")) actualCodes.add(item.path("code").asText());
        assertThat(actualCodes).containsExactlyElementsOf(candidates);
        assertThat(mapping.path("edition").asText()).isEqualTo("ISIC Rev.5");
        assertThat(mapping.path("status").asText()).isEqualTo(candidates.size() == 1 ? "AUTO_MAPPED" : "REQUIRES_ACTIVITY_DETAIL");
        assertThat(mapping.path("requiresActivityDetail").asBoolean()).isEqualTo(candidates.size() > 1);
        if (candidates.size() == 1) assertThat(mapping.path("mappedCode").asText()).isEqualTo(candidates.get(0));
        else assertThat(mapping.path("mappedCode").isNull()).isTrue();
        for (JsonNode response : List.of(search.get(0), detail, saved, listSite)) {
            assertThat(response.path("isicCodes").asText()).isEqualTo(ksic.equals("01110") ? "0111, 0112" : "0111");
            assertThat(response.path("isicNames").asText()).isEqualTo(pressureNames);
            assertThat(response.path("multiIsic").asBoolean()).isEqualTo(ksic.equals("01110"));
            assertThat(response.path("industryMapping")).isEqualTo(mapping);
        }
        assertThat(saved.path("industryCode").asText()).isEqualTo(ksic);
        return mapping;
    }

    private long createSite(String ksic, ActorAuthenticationToken token, JsonNode mapping) throws Exception {
        JsonNode result = json.readTree(mvc.perform(post("/api/v1/sites").with(authentication(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"분류 조회 시험 사업장\",\"lat\":37.5,\"lng\":127.0,\"industryCode\":\"" + ksic + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertThat(result.path("isicCodes").asText()).isEqualTo(ksic.equals("01110") ? "0111, 0112" : "0111");
        assertThat(result.path("multiIsic").asBoolean()).isEqualTo(ksic.equals("01110"));
        if (mapping == null) assertThat(result.path("industryMapping").isNull()).isTrue();
        else assertThat(result.path("industryMapping")).isEqualTo(mapping);
        return result.path("id").asLong();
    }

    private void assertKeywordContract(String keyword, ActorAuthenticationToken token, String pressureNames,
                                       JsonNode mapping) throws Exception {
        JsonNode result = json.readTree(mvc.perform(get("/api/v1/reference/industries").param("q", keyword)
                .with(authentication(token))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(result.size()).isEqualTo(1);
        assertThat(result.get(0).path("code").asText()).isEqualTo("01110");
        assertThat(result.get(0).path("isicNames").asText()).isEqualTo(pressureNames);
        assertThat(result.get(0).path("industryMapping")).isEqualTo(mapping);
    }

    private void labelMapping(long id, String marker) {
        jdbc.update("""
                update table_version set label=?,metadata=jsonb_set(metadata,'{source_versions,fixture}',to_jsonb(?::text),true)
                where id=?
                """, "합성 매핑 " + marker, marker, id);
    }

    private void assertProvenance(JsonNode mapping, long version, String marker, String fingerprint) {
        JsonNode provenance = mapping.path("provenance");
        assertThat(provenance.path("versionId").asLong()).isEqualTo(version);
        assertThat(provenance.path("label").asText()).isEqualTo("합성 매핑 " + marker);
        assertThat(provenance.path("fileSha256").asText()).isEqualTo(fingerprint);
        assertThat(provenance.path("sources").path("fixture").asText()).isEqualTo(marker);
        assertThat(provenance.path("sources").path("isic").asText()).isEqualTo("ISIC Rev.5");
    }

    private static String legacyNames(String ksic) {
        return ksic.equals("01110") ? "기존 첫 국제 업종, 기존 둘째 국제 업종" : "기존 첫 국제 업종";
    }

    private static ActorAuthenticationToken actor(long org) {
        Jwt jwt = Jwt.withTokenValue("mapping-query-test").header("alg", "none").subject("1").build();
        return new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CORP")), new Actor(1L, MemberRole.CORP, org));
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

    private long applyLegacy(byte[] bytes) {
        var parsed = legacyReader.validate(new ByteArrayInputStream(bytes));
        assertThat(parsed.ok()).isTrue();
        var applied = service.apply(parsed, hash(bytes));
        assertThat(applied.applied()).isTrue();
        return applied.versions().get("INDUSTRY_PRESSURE");
    }

    private long activePressureId() {
        return jdbc.queryForObject("select id from table_version where kind='INDUSTRY_PRESSURE' and active", Long.class);
    }

    private String currentIsic4Basis() {
        return "{\"isics\":" + jsonRows("isic") + ",\"links\":" + jsonRows("industry_isic") + "}";
    }

    private void assertPressureBasis(long version, String expected) {
        assertThat(jdbc.queryForObject("""
                select metadata->'isic4_basis' = ?::jsonb from table_version
                where id=? and kind='INDUSTRY_PRESSURE'
                """, Boolean.class, expected, version)).isTrue();
    }

    private void assertMappingBasis(String expected) {
        assertThat(jdbc.queryForObject("""
                select metadata->'isic4_basis' = ?::jsonb from table_version
                where kind='INDUSTRY_MAPPING' order by id desc limit 1
                """, Boolean.class, expected)).isTrue();
    }

    private static String updatedBasis() {
        return """
                {"isics":[
                    {"code":"0111","name_ko":"갱신 국제 업종 0111 v2","name_en":"Updated ISIC4 0111 v2","revision":4},
                    {"code":"0112","name_ko":"갱신 국제 업종 0112 v2","name_en":"Updated ISIC4 0112 v2","revision":4}
                ],"links":[
                    {"industry_code":"01110","isic_code":"0111","encore_match":"division","encore_row_id":"updated-v2-row-1","version":"legacy-v2","ref_date":"2026-10-24"},
                    {"industry_code":"01110","isic_code":"0112","encore_match":"division","encore_row_id":"updated-v2-row-2","version":"legacy-v2","ref_date":"2026-10-24"},
                    {"industry_code":"35119","isic_code":"0111","encore_match":"division","encore_row_id":"updated-v2-row-3","version":"legacy-v2","ref_date":"2026-10-24"}
                ]}
                """;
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
                "pressure_type", "pressure_level", "priority_matrix", "issue_activity", "indicator", "site", "assessment", "report_snapshot", "data_source")) {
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
