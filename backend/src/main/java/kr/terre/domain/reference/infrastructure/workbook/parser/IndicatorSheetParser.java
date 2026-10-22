package kr.terre.domain.reference.infrastructure.workbook.parser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import kr.terre.domain.reference.infrastructure.workbook.WorkbookTable;
import kr.terre.domain.reference.model.CompanyWorkbookData.Indicator;

public final class IndicatorSheetParser {
    private static final Pattern FRAMEWORK = Pattern.compile(
            "(TNFD|GRI[\\s_·]*101|ESRS[\\s_·]*E4|CDSB)(?:\\s*\\([^()]+\\)|\\s+[^()]+)?",
            Pattern.CASE_INSENSITIVE);
    private static final Map<String, String> CLASSES = Map.of("확보완료", "SECURED", "확보가능", "OBTAINABLE", "기업입력", "CORP_INPUT");

    public List<Indicator> parse(WorkbookTable table) {
        if (table == null || !table.require("framework", "indicator_id", "evidence_id", "evidence_name_ko", "evidence_class")) {
            return List.of();
        }
        List<Indicator> result = new ArrayList<>();
        Map<String, Integer> sorts = new LinkedHashMap<>();
        for (var row : table.rows()) {
            String raw = table.get(row, "framework");
            if (raw.isEmpty()) {
                table.problem(row, "framework", "REQUIRED_VALUE", "공시 기준이 비어 있습니다");
                continue;
            }
            var matched = FRAMEWORK.matcher(raw);
            if (!matched.matches()) {
                table.warning(row, "framework", "UNKNOWN_FRAMEWORK", "지원하지 않는 공시 기준의 행을 건너뛰었습니다");
                continue;
            }
            String framework = WorkbookTable.compact(matched.group(1)).replaceAll("[_·]", "");
            if (framework.equals("ESRSE4")) {
                framework = "ESRS_E4";
            }
            String input = table.get(row, "input_type").toLowerCase(Locale.ROOT);
            if (!Set.of("auto", "map", "text", "number", "file", "csv").contains(input)) {
                table.warning(row, "input_type", "UNKNOWN_INPUT_TYPE", "입력 방식을 text로 읽었습니다");
                input = "text";
            }
            String classification = CLASSES.getOrDefault(WorkbookTable.compact(table.get(row, "evidence_class")), "");
            result.add(new Indicator(framework, table.get(row, "evidence_id"), table.get(row, "evidence_name_ko"),
                    table.get(row, "indicator_id"), table.optional(row, "indicator_name_ko"),
                    table.optional(row, "indicator_name_orig"), table.optional(row, "summary_ko"),
                    table.optional(row, "leap_stage"), classification, table.optional(row, "supply_channel"), input,
                    table.optional(row, "mvp_scope"), table.optional(row, "gri_tnfd_crosswalk"),
                    table.optional(row, "esrs_set1_crosswalk"), sorts.merge(framework, 1, Integer::sum), table.source(row)));
        }
        return result;
    }
}
