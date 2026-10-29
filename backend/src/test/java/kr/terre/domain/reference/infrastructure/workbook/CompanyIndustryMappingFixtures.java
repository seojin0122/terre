package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** 기존 가상 대조표와 공식 연계 양식을 함께 검증할 때 쓰는 시험 자료. */
public final class CompanyIndustryMappingFixtures {
    private CompanyIndustryMappingFixtures() {}

    public record MappingRow(String ksic, String isic4, String isic5, String title, boolean review) {}

    public static byte[] legacy(int revision) throws IOException {
        try (var workbook = WorkbookFixtures.workbook()) {
            var industry = workbook.getSheet("02_업종-압력");
            for (int row = 1; row <= 2; row++) {
                industry.getRow(row).getCell(WorkbookFixtures.column(industry, "version")).setCellValue("legacy-v" + revision);
            }
            var links = workbook.getSheet("04_KSIC-ISIC연계");
            links.getRow(0).createCell(4).setCellValue("isic4_name_ko");
            links.getRow(0).createCell(5).setCellValue("encore_match");
            links.getRow(0).createCell(6).setCellValue("encore_row_id");
            links.getRow(0).createCell(7).setCellValue("version");
            links.getRow(0).createCell(8).setCellValue("ref_date");
            WorkbookFixtures.row(links, 1, "01110", "0111", "Legacy first " + revision, "Y", "기존 첫 국제 업종",
                    "class", "fixture-encore-first", "legacy-v" + revision, "2026-10-22");
            WorkbookFixtures.row(links, 2, "01110", "0112", "Legacy second " + revision, "Y", "기존 둘째 국제 업종",
                    "group", "fixture-encore-second", "legacy-v" + revision, "2026-10-22");
            WorkbookFixtures.row(links, 3, "35119", "0111", "Legacy first " + revision, "N", "기존 첫 국제 업종",
                    "class", "fixture-encore-energy", "legacy-v" + revision, "2026-10-22");
            return WorkbookFixtures.bytes(workbook);
        }
    }

    public static List<MappingRow> rows(int count, boolean extraPath, boolean reversed) {
        var rows = new ArrayList<MappingRow>();
        for (int candidate = 1; candidate <= count; candidate++) {
            String code = String.format("%04d", 9000 + candidate);
            rows.add(new MappingRow("01110", "0111", code, "ISIC5 " + code, count > 1));
        }
        if (extraPath) {
            rows.add(new MappingRow("01110", "0112", "9001", "ISIC5 9001", count > 1));
        }
        rows.add(new MappingRow("35119", "0111", "9901", "ISIC5 9901", false));
        if (reversed) Collections.reverse(rows);
        return rows;
    }

    public static byte[] mapping(int count, boolean extraPath, boolean reversed) throws IOException {
        return mapping(rows(count, extraPath, reversed));
    }

    public static byte[] mapping(List<MappingRow> rows) throws IOException {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var master = workbook.createSheet("KSIC11_ISIC5_MASTER");
            WorkbookFixtures.row(master, 0, "ksic11_code", "ksic11_name_ko", "isic4_code", "isic5_code",
                    "isic5_title_un", "mapping_status", "requires_activity_detail");
            Map<String, TreeSet<String>> candidates = new LinkedHashMap<>();
            int line = 1;
            for (MappingRow source : rows) {
                WorkbookFixtures.row(master, line++, source.ksic(), name(source.ksic()), source.isic4(), source.isic5(),
                        source.title(), source.review() ? "MULTIPLE_ISIC5_CANDIDATES" : "UNAMBIGUOUS_FINAL", source.review());
                candidates.computeIfAbsent(source.ksic(), key -> new TreeSet<>()).add(source.isic5());
            }
            var summary = workbook.createSheet("KSIC11_SUMMARY");
            var review = workbook.createSheet("REVIEW_REQUIRED");
            for (Sheet sheet : List.of(summary, review)) {
                WorkbookFixtures.row(sheet, 0, "ksic11_code", "ksic11_name_ko", "isic5_candidate_count",
                        "isic5_codes", "mapping_status", "requires_activity_detail");
            }
            int summaryRow = 1, reviewRow = 1;
            for (var entry : candidates.entrySet()) {
                boolean multiple = entry.getValue().size() > 1;
                Object[] values = {entry.getKey(), name(entry.getKey()), entry.getValue().size(),
                        String.join(" | ", entry.getValue()), multiple ? "MULTIPLE_ISIC5_CANDIDATES" : "UNAMBIGUOUS_FINAL", multiple};
                WorkbookFixtures.row(summary, summaryRow++, values);
                if (multiple) WorkbookFixtures.row(review, reviewRow++, values);
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private static String name(String code) {
        return "35119".equals(code) ? "시험 발전업" : "시험 업종";
    }
}
