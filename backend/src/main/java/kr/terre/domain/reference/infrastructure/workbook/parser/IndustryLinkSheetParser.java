package kr.terre.domain.reference.infrastructure.workbook.parser;

import java.util.ArrayList;
import java.util.List;
import kr.terre.domain.reference.infrastructure.workbook.WorkbookTable;
import kr.terre.domain.reference.model.CompanyWorkbookData.IndustryLink;

public final class IndustryLinkSheetParser {
    public List<IndustryLink> parse(WorkbookTable table) {
        if (table == null || !table.require("ksic11_code", "isic4_code")) {
            return List.of();
        }
        String flag = table.starting("review_flag");
        List<IndustryLink> result = new ArrayList<>();
        for (var row : table.rows()) {
            String review = table.get(row, flag);
            if (!review.isEmpty() && !"Y".equalsIgnoreCase(review) && !"N".equalsIgnoreCase(review)) {
                table.problem(row, flag, "INVALID_VALUE", "복수 업종 대응은 Y 또는 N으로 입력해 주세요");
            }
            result.add(new IndustryLink(WorkbookTable.ksic(table.get(row, "ksic11_code")), WorkbookTable.digits(table.get(row, "isic4_code"), 4),
                    table.optional(row, "isic4_name_en"), "Y".equalsIgnoreCase(table.get(row, flag)), table.source(row)));
        }
        return result;
    }
}
