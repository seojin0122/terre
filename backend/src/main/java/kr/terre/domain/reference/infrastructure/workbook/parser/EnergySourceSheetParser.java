package kr.terre.domain.reference.infrastructure.workbook.parser;

import java.util.ArrayList;
import java.util.List;
import kr.terre.domain.reference.infrastructure.workbook.WorkbookTable;
import kr.terre.domain.reference.model.CompanyWorkbookData.EnergySource;

public final class EnergySourceSheetParser {
    public List<EnergySource> parse(WorkbookTable table) {
        if (table == null || !table.require("energy_source_id", "energy_source_ko")) {
            return List.of();
        }
        var columns = table.pressureColumns();
        List<EnergySource> result = new ArrayList<>();
        for (var row : table.rows()) {
            result.add(new EnergySource(table.get(row, "energy_source_id"), table.get(row, "energy_source_ko"),
                    table.optional(row, "encore_activity_en"), result.size() + 1, table.levels(row, columns), table.source(row)));
        }
        return result;
    }
}
