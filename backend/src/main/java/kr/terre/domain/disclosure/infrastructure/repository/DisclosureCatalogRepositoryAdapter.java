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
        carryManualInputs(codesByFramework.keySet().stream().toList());
        return indicators.size();
    }

    /** 화면용 코드를 새 근거항목으로 옮길 때 원본과 새 항목의 기존 입력을 모두 보존한다. */
    private void carryManualInputs(List<String> frameworks) {
        String placeholders = String.join(",", Collections.nCopies(frameworks.size(), "?"));
        jdbc.update("""
                INSERT INTO evidence(org_id,site_id,indicator_id,value_text,value_num,unit,source_kind,
                    source_label,upload_id,confidence,verification,class,origin_key,updated_at)
                SELECT e.org_id,e.site_id,n.id,e.value_text,e.value_num,e.unit,e.source_kind,
                    e.source_label,e.upload_id,e.confidence,e.verification,e.class,'manual',e.updated_at
                FROM evidence e JOIN indicator o ON o.id=e.indicator_id AND NOT o.active
                JOIN indicator n ON n.id=(SELECT min(x.id) FROM indicator x
                    WHERE x.active AND x.evidence_rule='corp' AND x.framework_code=o.framework_code
                      AND x.screen_code=o.code AND x.site_scoped=(e.site_id IS NOT NULL)
                      AND coalesce(x.input_type,'text')=coalesce(o.input_type,'text'))
                WHERE e.origin_key='manual'
                  AND (nullif(btrim(e.value_text),'') IS NOT NULL OR e.value_num IS NOT NULL OR e.upload_id IS NOT NULL)
                  AND o.framework_code IN (
                """ + placeholders + ") ON CONFLICT (org_id,indicator_id,coalesce(site_id,0),origin_key) DO NOTHING",
                frameworks.toArray());
    }
}
