package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 지표 적용은 실제 PostgreSQL에서 확인하고, 시험 중 변경한 값은 모두 롤백한다. */
@Tag("integration")
@SpringBootTest
@Transactional
class ApplyDisclosureCatalogIntegrationTest {
    @Autowired
    ApplyDisclosureCatalogService service;
    @Autowired
    JdbcTemplate jdbc;

    @Test
    void 지표를_재적용해도_번호와_초안은_보존하고_해당_기준의_누락지표만_끈다() {
        jdbc.update("""
                INSERT INTO indicator (framework_code, code, name, draft_template)
                VALUES ('TNFD', 'IT-RETAIN', 'before', 'kept template'),
                       ('TNFD', 'IT-REMOVED', 'removed', NULL), ('CDSB', 'IT-OTHER', 'other', NULL)
                """);
        long originalId = jdbc.queryForObject("SELECT id FROM indicator WHERE code = 'IT-RETAIN' AND framework_code = 'TNFD'", Long.class);
        var refDate = LocalDate.of(2026, 10, 23);
        var rows = List.of(new DisclosureIndicatorInput("TNFD", "IT-RETAIN", "사업장별 시험 지표", "Strategy A",
                "시험 공시", "Test disclosure", "요약", "E", "CORP_INPUT", "기업 입력", "text", "MVP",
                "TNFD crosswalk", "ESRS crosswalk", 9));

        assertThat(service.apply(rows, "test", "v1", refDate)).isEqualTo(1);
        assertThat(service.apply(rows, "test", "v1", refDate)).isEqualTo(1);

        var saved = jdbc.queryForMap("SELECT * FROM indicator WHERE code = 'IT-RETAIN' AND framework_code = 'TNFD'");
        assertThat(saved).containsEntry("id", originalId).containsEntry("draft_template", "kept template")
                .containsEntry("active", true).containsEntry("site_scoped", true).containsEntry("screen_code", "STR-A")
                .containsEntry("data_version", "v1").containsEntry("ref_date", java.sql.Date.valueOf(refDate))
                .containsEntry("evidence_rule", "corp").containsEntry("pillar", "전략")
                .containsEntry("disclosure_name_orig", "Test disclosure");
        assertThat(jdbc.queryForObject("SELECT active FROM indicator WHERE code = 'IT-REMOVED' AND framework_code = 'TNFD'", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT active FROM indicator WHERE code = 'IT-OTHER' AND framework_code = 'CDSB'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM indicator WHERE code = 'IT-RETAIN' AND framework_code = 'TNFD'", Integer.class)).isEqualTo(1);
    }
}
