package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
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

    public enum LegacyLinks { PRESENT, ABSENT, EMPTY }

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

    /** 후속 대조표는 압력값과 모든 ENCORE 근거 칸을 함께 바꾼다. */
    public static byte[] updatedLegacy(int revision, LegacyLinks linkSheet) throws IOException {
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(legacy(revision)))) {
            var industry = workbook.getSheet("02_업종-압력");
            industry.getRow(1).getCell(WorkbookFixtures.column(industry, "P01")).setCellValue("높음");
            var links = workbook.getSheet("04_KSIC-ISIC연계");
            for (int row = 1; row <= links.getLastRowNum(); row++) {
                var values = links.getRow(row);
                String code = values.getCell(1).getStringCellValue();
                values.getCell(2).setCellValue("Updated ISIC4 " + code + " v" + revision);
                values.getCell(4).setCellValue("갱신 국제 업종 " + code + " v" + revision);
                values.getCell(5).setCellValue("division");
                values.getCell(6).setCellValue("updated-v" + revision + "-row-" + row);
                values.getCell(8).setCellValue(LocalDate.of(2026, 10, 22).plusDays(revision).toString());
            }
            if (linkSheet == LegacyLinks.ABSENT) {
                workbook.removeSheetAt(workbook.getSheetIndex(links));
            } else if (linkSheet == LegacyLinks.EMPTY) {
                for (int row = links.getLastRowNum(); row > 0; row--) {
                    links.removeRow(links.getRow(row));
                }
            }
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
