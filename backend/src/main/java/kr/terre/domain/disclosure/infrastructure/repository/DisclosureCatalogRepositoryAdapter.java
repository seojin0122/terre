package kr.terre.domain.disclosure.infrastructure.repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.disclosure.model.DisclosureCatalogRepository;
import kr.terre.domain.disclosure.model.DisclosureIndicator;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class DisclosureCatalogRepositoryAdapter implements DisclosureCatalogRepository {
    private final JdbcTemplate jdbc;

    @Override
    public int apply(List<DisclosureIndicator> indicators, String source, String dataVersion, LocalDate refDate) {
        if (indicators.isEmpty()) {
            return 0;
        }
        Map<String, List<String>> codesByFramework = new LinkedHashMap<>();
        List<Object[]> parameters = indicators.stream().map(indicator -> {
            codesByFramework.computeIfAbsent(indicator.framework(), ignored -> new ArrayList<>()).add(indicator.code());
            return new Object[] {indicator.framework(), indicator.code(), indicator.name(), indicator.pillar(),
                    indicator.evidenceRule(), indicator.summary(), indicator.sort(), source, indicator.disclosureCode(),
                    indicator.disclosureName(), indicator.disclosureNameOrig(), indicator.summary(), indicator.leapStage(),
                    indicator.evidenceClass(), indicator.supplyChannel(), indicator.inputType(), indicator.mvpScope(),
                    indicator.crosswalkTnfd(), indicator.crosswalkEsrs(), indicator.screenCode(), dataVersion,
                    refDate == null ? null : Date.valueOf(refDate), indicator.siteScoped()};
        }).toList();
        jdbc.batchUpdate("""
                INSERT INTO indicator (framework_code, code, name, pillar, evidence_rule, required_data, sort, source,
                    active, disclosure_code, disclosure_name, disclosure_name_orig, summary, leap_stage, evidence_class,
                    supply_channel, input_type, mvp_scope, crosswalk_tnfd, crosswalk_esrs, screen_code, data_version,
                    ref_date, site_scoped)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (framework_code, code) DO UPDATE SET
                    name = EXCLUDED.name, pillar = EXCLUDED.pillar, evidence_rule = EXCLUDED.evidence_rule,
                    required_data = EXCLUDED.required_data, sort = EXCLUDED.sort, source = EXCLUDED.source, active = TRUE,
                    disclosure_code = EXCLUDED.disclosure_code, disclosure_name = EXCLUDED.disclosure_name,
                    disclosure_name_orig = EXCLUDED.disclosure_name_orig, summary = EXCLUDED.summary,
                    leap_stage = EXCLUDED.leap_stage, evidence_class = EXCLUDED.evidence_class,
                    supply_channel = EXCLUDED.supply_channel, input_type = EXCLUDED.input_type, mvp_scope = EXCLUDED.mvp_scope,
                    crosswalk_tnfd = EXCLUDED.crosswalk_tnfd, crosswalk_esrs = EXCLUDED.crosswalk_esrs,
                    screen_code = EXCLUDED.screen_code, data_version = EXCLUDED.data_version,
                    ref_date = EXCLUDED.ref_date, site_scoped = EXCLUDED.site_scoped
                """, parameters);
        codesByFramework.forEach((framework, codes) -> {
            var arguments = new ArrayList<Object>();
            arguments.add(framework);
            arguments.addAll(codes);
            String placeholders = String.join(",", Collections.nCopies(codes.size(), "?"));
            jdbc.update("UPDATE indicator SET active = FALSE WHERE framework_code = ? AND code NOT IN ("
                    + placeholders + ")", arguments.toArray());
        });
        return indicators.size();
    }
}
