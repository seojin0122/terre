package kr.terre.domain.reference.infrastructure.workbook.parser;

import java.util.ArrayList;
import java.util.List;
import kr.terre.domain.reference.infrastructure.workbook.WorkbookTable;
import kr.terre.domain.reference.model.CompanyWorkbookData.IndustryLink;
import kr.terre.domain.reference.model.CompanyWorkbookData.Isic;

public final class IndustryLinkSheetParser {
    public record Result(List<Isic> isics, List<IndustryLink> links) {}

    public Result parse(WorkbookTable table) {
        if (table == null || !table.require("ksic11_code", "isic4_code")) {
            return new Result(List.of(), List.of());
        }
        List<Isic> isics = new ArrayList<>();
        List<IndustryLink> links = new ArrayList<>();
        for (var row : table.rows()) {
            String isicCode = table.digits(row, "isic4_code", 4);
            isics.add(new Isic(isicCode, table.optional(row, "isic4_name_ko"),
                    table.optional(row, "isic4_name_en"), table.source(row)));
            links.add(new IndustryLink(table.digits(row, "ksic11_code", 5), isicCode,
                    table.optional(row, "encore_match"), table.optional(row, "encore_row_id"),
                    table.optional(row, "version"), table.date(row, "ref_date"), table.source(row)));
        }
        return new Result(List.copyOf(isics), List.copyOf(links));
    }
}
