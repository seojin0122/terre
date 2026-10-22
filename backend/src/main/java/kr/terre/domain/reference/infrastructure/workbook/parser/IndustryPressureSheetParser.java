package kr.terre.domain.reference.infrastructure.workbook.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import kr.terre.domain.reference.infrastructure.workbook.WorkbookTable;
import kr.terre.domain.reference.model.CompanyWorkbookData.Industry;

public final class IndustryPressureSheetParser {
    private static final Pattern ENERGY_SOURCE_MODE = Pattern.compile("(auto|select|none)(?:\\s*\\([^()]+\\))?");

    public List<Industry> parse(WorkbookTable table) {
        if (table == null || !table.require("ksic11_code", "ksic11_name_ko")) {
            return List.of();
        }
        var columns = table.pressureColumns();
        List<Industry> result = new ArrayList<>();
        for (var row : table.rows()) {
            String mode = table.get(row, "energy_source_mode").toLowerCase(Locale.ROOT);
            String energyMode = null;
            if (!mode.isEmpty()) {
                var match = ENERGY_SOURCE_MODE.matcher(mode);
                if (match.matches()) {
                    energyMode = match.group(1);
                } else {
                    table.problem(row, "energy_source_mode", "INVALID_VALUE",
                            "발전원 처리 방식은 auto, select, none 또는 코드 뒤에 괄호 설명을 붙인 형식이어야 합니다");
                }
            }
            result.add(new Industry(table.digits(row, "ksic11_code", 5), table.get(row, "ksic11_name_ko"),
                    table.optional(row, "isic4_codes"), table.optional(row, "isic4_names_ko"),
                    table.integer(row, "n_encore_rows"), energyMode, table.optional(row, "energy_source_id_auto"),
                    table.optional(row, "agg_note"), table.levels(row, columns), table.source(row)));
        }
        return result;
    }
}
