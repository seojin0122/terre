package kr.terre.domain.evidence.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** 빈 DB 구조와 develop V27에서의 추가 적용을 전용 DB의 임시 스키마로 검사한다. */
@Tag("integration")
class SiteMaterialMigrationIntegrationTest {
    @ParameterizedTest @ValueSource(booleans={false,true})
    void 빈_스키마와_develop_V27에서_자료표를_추가하고_기존_마이그레이션을_보존한다(boolean upgrade) {
        String url=System.getenv("SPRING_DATASOURCE_URL");
        if(url==null || !url.matches("jdbc:postgresql://[^/]+/terre_(regions|tiles)_test(?:\\?.*)?"))
            throw new IllegalStateException("전용 PostGIS 테스트 DB를 지정해 주세요");
        var database=new DriverManagerDataSource(url,System.getenv("SPRING_DATASOURCE_USERNAME"),
                System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD",""));
        var jdbc=new JdbcTemplate(database);
        String schema="material_migration_"+UUID.randomUUID().toString().replace("-","");
        Integer checksum=null;
        try {
            if(upgrade) {
                Flyway.configure().dataSource(database).schemas(schema).defaultSchema(schema).target("27").load().migrate();
                assertThat(jdbc.queryForObject("SELECT to_regclass(?) IS NULL",Boolean.class,schema+".site_material")).isTrue();
                checksum=jdbc.queryForObject("SELECT checksum FROM "+schema+".flyway_schema_history WHERE version='27'",Integer.class);
                assertThat(jdbc.queryForObject("SELECT value FROM "+schema+".app_setting WHERE key='analysis.radii_km'",String.class))
                        .isEqualTo("1,5,10");
            }
            var flyway=Flyway.configure().dataSource(database).schemas(schema).defaultSchema(schema).load();
            flyway.migrate();
            flyway.validate();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".site_material",Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".survey_summary",Long.class)).isZero();
            assertThat(jdbc.queryForList("SELECT version FROM "+schema+".flyway_schema_history WHERE version IN ('27','28') AND success ORDER BY version",String.class))
                    .containsExactly("27","28");
            if(upgrade) assertThat(jdbc.queryForObject("SELECT checksum FROM "+schema+".flyway_schema_history WHERE version='27'",Integer.class))
                    .isEqualTo(checksum);
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");
        }
    }
}
