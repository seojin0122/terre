package kr.terre.domain.reference.infrastructure.workbook.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import kr.terre.domain.reference.infrastructure.workbook.WorkbookTable;
import kr.terre.domain.reference.model.CompanyWorkbookData.Industry;

public final class IndustryPressureSheetParser {
    public List<Industry> parse(WorkbookTable table) {
        if (table == null || !table.require("ksic11_code", "ksic11_name_ko")) {
            return List.of();
        }
        var columns = table.pressureColumns();
        List<Industry> result = new ArrayList<>();
        for (var row : table.rows()) {
            String mode = table.get(row, "energy_source_mode").toLowerCase(Locale.ROOT);
            String energyMode = mode.isEmpty() ? null : mode.startsWith("auto") ? "auto"
                    : mode.startsWith("select") ? "select" : "none";
            result.add(new Industry(WorkbookTable.ksic(table.get(row, "ksic11_code")), table.get(row, "ksic11_name_ko"),
                    table.optional(row, "isic4_codes"), table.optional(row, "isic4_names_ko"),
                    table.integer(row, "n_encore_rows"), energyMode, table.optional(row, "energy_source_id_auto"),
                    table.optional(row, "agg_note"), table.levels(row, columns), table.source(row)));
        }
        return result;
    }
}
