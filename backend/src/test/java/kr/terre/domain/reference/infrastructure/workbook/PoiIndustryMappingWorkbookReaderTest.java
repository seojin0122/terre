package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import kr.terre.domain.reference.infrastructure.workbook.CompanyIndustryMappingFixtures.MappingRow;
import kr.terre.domain.reference.model.IndustryMappingWorkbook;
import kr.terre.global.exception.CustomException;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PoiIndustryMappingWorkbookReaderTest {
    private final PoiIndustryMappingWorkbookReader reader = new PoiIndustryMappingWorkbookReader();

    private IndustryMappingWorkbook read(byte[] bytes) {
        return reader.read(new ByteArrayInputStream(bytes));
    }

    private byte[] edit(byte[] bytes, Consumer<XSSFWorkbook> change) throws Exception {
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            change.accept(workbook);
            return WorkbookFixtures.bytes(workbook);
        }
    }

    static Stream<Arguments> candidateCases() {
        return Stream.of(1, 2, 3, 19).flatMap(count -> Stream.of(false, true)
                .flatMap(extra -> Stream.of(false, true).map(reverse -> Arguments.of(count, extra, reverse))));
    }

    @ParameterizedTest
    @MethodSource("candidateCases")
    void 후보_전체를_유지하고_같은_후보의_다른_중간_경로는_원본대로_보존한다(
            int count, boolean extra, boolean reversed) throws Exception {
        byte[] input = CompanyIndustryMappingFixtures.mapping(count, extra, reversed);
        byte[] original = input.clone();
        var result = read(input);
        assertThat(result.errors()).isEmpty();
        assertThat(result.industries()).containsOnlyKeys("01110", "35119");
        assertThat(result.links()).filteredOn(link -> link.ksicCode().equals("01110"))
                .extracting(link -> link.isicCode()).containsExactlyElementsOf(Stream.iterate(1, i -> i + 1).limit(count)
                        .map(i -> String.format("%04d", 9000 + i)).toList());
        assertThat(result.links()).hasSize(count + 1).allSatisfy(link -> {
            assertThat(link.encoreMatch()).isNull();
            assertThat(link.encoreRowId()).isNull();
            assertThat(link.version()).isNull();
            assertThat(link.refDate()).isNull();
        });
        assertThat(result.paths()).hasSize(count + 1 + (extra ? 1 : 0));
        if (extra) assertThat(result.paths()).filteredOn(path -> path.ksicCode().equals("01110")
                && path.isic5Code().equals("9001")).extracting(path -> path.isic4Code()).containsExactlyInAnyOrder("0111", "0112");
        assertThat(input).isEqualTo(original);
        assertThatThrownBy(() -> result.links().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"summaryCount", "summaryCodes", "summaryMissing", "summaryDuplicate", "summaryExtra",
            "reviewMissing", "reviewSingle", "reviewCodes", "reviewCount", "summaryFlag", "reviewFlag",
            "masterStatus", "masterFlag"})
    void 요약과_검토대상과_원본의_후보_또는_상태가_불일치하면_거절한다(String mutation) throws Exception {
        byte[] bytes = edit(CompanyIndustryMappingFixtures.mapping(2, false, false), workbook -> {
            var master = workbook.getSheet(PoiIndustryMappingWorkbookReader.MASTER);
            var summary = workbook.getSheet(PoiIndustryMappingWorkbookReader.SUMMARY);
            var review = workbook.getSheet(PoiIndustryMappingWorkbookReader.REVIEW);
            switch (mutation) {
                case "summaryCount" -> summary.getRow(1).getCell(2).setCellValue(1);
                case "summaryCodes" -> summary.getRow(1).getCell(3).setCellValue("9001");
                case "summaryMissing" -> summary.removeRow(summary.getRow(1));
                case "summaryDuplicate" -> WorkbookFixtures.row(summary, 3, "01110", "시험 업종", 2, "9001 | 9002",
                        "MULTIPLE_ISIC5_CANDIDATES", true);
                case "summaryExtra" -> WorkbookFixtures.row(summary, 3, "99999", "시험 업종", 1, "9001", "UNAMBIGUOUS_FINAL", false);
                case "reviewMissing" -> review.removeRow(review.getRow(1));
                case "reviewSingle" -> WorkbookFixtures.row(review, 2, "35119", "시험 발전업", 1, "9901", "UNAMBIGUOUS_FINAL", false);
                case "reviewCodes" -> review.getRow(1).getCell(3).setCellValue("9001 | 9901");
                case "reviewCount" -> review.getRow(1).getCell(2).setCellValue(1);
                case "summaryFlag" -> summary.getRow(1).getCell(5).setCellValue(false);
                case "reviewFlag" -> review.getRow(1).getCell(5).setCellValue(false);
                case "masterStatus" -> master.getRow(1).getCell(5).setCellValue("UNAMBIGUOUS_FINAL");
                case "masterFlag" -> master.getRow(1).getCell(6).setCellValue(false);
                default -> throw new AssertionError();
            }
        });
        assertThat(read(bytes).ok()).isFalse();
        assertThat(read(bytes).errors()).anyMatch(error -> error.code().equals("CANDIDATE_MISMATCH")
                || error.code().equals("DUPLICATE_VALUE"));
    }

    @Test
    void 같은_삼중_경로의_반복은_다른_중간_경로와_구분해_거절한다() throws Exception {
        var rows = new ArrayList<>(CompanyIndustryMappingFixtures.rows(1, false, false));
        rows.add(rows.get(0));
        assertThat(read(CompanyIndustryMappingFixtures.mapping(rows)).errors())
                .anyMatch(error -> error.code().equals("DUPLICATE_PATH"));
    }

    @Test
    void 같은_코드의_명칭_충돌을_후보_중복제거로_숨기지_않는다() throws Exception {
        var rows = List.of(new MappingRow("01110", "0111", "9001", "출력금지_첫명칭", false),
                new MappingRow("35119", "0111", "9001", "출력금지_다른명칭", false));
        var result = read(CompanyIndustryMappingFixtures.mapping(rows));
        assertThat(result.errors()).anyMatch(error -> error.code().equals("INCONSISTENT_ISIC"));
        assertThat(result.errors().toString()).doesNotContain("출력금지_첫명칭", "출력금지_다른명칭");
    }

    @Test
    void 같은_KSIC의_명칭_충돌도_거절한다() throws Exception {
        var bytes = edit(CompanyIndustryMappingFixtures.mapping(2, false, false), workbook ->
                workbook.getSheet(PoiIndustryMappingWorkbookReader.MASTER).getRow(2).getCell(1).setCellValue("출력금지_충돌"));
        assertThat(read(bytes).errors()).anyMatch(error -> error.code().equals("INCONSISTENT_INDUSTRY"));
        assertThat(read(bytes).errors().toString()).doesNotContain("출력금지_충돌");
    }

    @Test
    void 승인된_4711_두_표기만_통일하고_같은_후보의_경로는_모두_보존한다() throws Exception {
        String title = "Non-specialized retail sale with food, beverages or tobacco predominating";
        var rows = List.of(new MappingRow("01110", "0111", "4711", title, false),
                new MappingRow("01110", "0112", "4711", "Non-specialized retail sale, with food, beverages or tobacco predominating", false),
                new MappingRow("35119", "0111", "9901", "Other title", false));
        var result = read(CompanyIndustryMappingFixtures.mapping(rows));
        assertThat(result.errors()).isEmpty();
        assertThat(result.isics()).filteredOn(isic -> isic.code().equals("4711"))
                .singleElement().satisfies(isic -> assertThat(isic.nameEn()).isEqualTo(title));
        assertThat(result.links()).filteredOn(link -> link.ksicCode().equals("01110")).hasSize(1);
        assertThat(result.paths()).filteredOn(path -> path.ksicCode().equals("01110")).hasSize(2);
    }

    @Test
    void 승인하지_않은_4711_명칭은_일괄_덮어쓰지_않고_거절한다() throws Exception {
        var rows = List.of(new MappingRow("01110", "0111", "4711", "출력금지_다른명칭", false));
        var result = read(CompanyIndustryMappingFixtures.mapping(rows));
        assertThat(result.ok()).isFalse();
        assertThat(result.errors().toString()).doesNotContain("출력금지_다른명칭");
    }

    @Test
    void 열_재배열과_숫자_원시값의_앞자리_0을_지원한다() throws Exception {
        var bytes = edit(CompanyIndustryMappingFixtures.mapping(1, false, false), workbook -> {
            var master = workbook.getSheet(PoiIndustryMappingWorkbookReader.MASTER);
            master.getRow(1).getCell(0).setCellValue(1110);
            master.getRow(1).getCell(2).setCellValue(111);
            master.getRow(1).getCell(3).setCellValue(112);
            workbook.getSheet(PoiIndustryMappingWorkbookReader.SUMMARY).getRow(1).getCell(3).setCellValue("0112");
            for (var sheet : workbook) sheet.shiftColumns(0, sheet.getRow(0).getLastCellNum() - 1, 2);
        });
        var result = read(bytes);
        assertThat(result.errors()).isEmpty();
        assertThat(result.links()).anySatisfy(link -> {
            assertThat(link.ksicCode()).isEqualTo("01110");
            assertThat(link.isicCode()).isEqualTo("0112");
            assertThat(link.source().columns()).containsEntry("isic5_code", 6);
        });
    }

    static Stream<Arguments> zeroIsicCodes() {
        return Stream.of(2, 3).flatMap(column -> Stream.of(false, true)
                .map(numeric -> Arguments.of(column, numeric)));
    }

    @ParameterizedTest
    @MethodSource("zeroIsicCodes")
    void 숫자와_문자열의_전체_0_국제_업종_코드를_거절한다(int column, boolean numeric) throws Exception {
        var rows = List.of(new MappingRow("01110", column == 2 ? "0000" : "0111",
                column == 3 ? "0000" : "9001", "Test title", false));
        var bytes = CompanyIndustryMappingFixtures.mapping(rows);
        if (numeric) {
            bytes = edit(bytes, workbook -> workbook.getSheet(PoiIndustryMappingWorkbookReader.MASTER)
                    .getRow(1).getCell(column).setCellValue(0));
        }
        var result = read(bytes);
        assertThat(result.ok()).isFalse();
        assertThat(result.errors()).anyMatch(error -> error.code().equals("INVALID_VALUE")
                && error.sheet().equals(PoiIndustryMappingWorkbookReader.MASTER) && error.column() == column + 1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 전체_0을_거절해도_정상_0111_코드의_앞자리_0은_보존한다(boolean numeric) throws Exception {
        var bytes = CompanyIndustryMappingFixtures.mapping(List.of(
                new MappingRow("01110", "0111", "0111", "Test title", false)));
        if (numeric) {
            bytes = edit(bytes, workbook -> {
                var master = workbook.getSheet(PoiIndustryMappingWorkbookReader.MASTER);
                master.getRow(1).getCell(2).setCellValue(111);
                master.getRow(1).getCell(3).setCellValue(111);
            });
        }
        var result = read(bytes);
        assertThat(result.errors()).isEmpty();
        assertThat(result.isics()).singleElement().satisfies(isic -> assertThat(isic.code()).isEqualTo("0111"));
        assertThat(result.paths()).containsExactly(new IndustryMappingWorkbook.MappingPath("01110", "0111", "0111", 2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"fraction", "fractionText", "boolean", "oversized", "empty", "formula", "error", "unusedFormula"})
    void 잘못된_후보_코드와_수식은_평가하거나_대체하지_않는다(String invalid) throws Exception {
        var bytes = edit(CompanyIndustryMappingFixtures.mapping(1, false, false), workbook -> {
            var master = workbook.getSheet(PoiIndustryMappingWorkbookReader.MASTER);
            var cell = master.getRow(1).getCell(3);
            switch (invalid) {
                case "fraction" -> cell.setCellValue(9001.1);
                case "fractionText" -> cell.setCellValue("9001.0");
                case "boolean" -> cell.setCellValue(true);
                case "oversized" -> cell.setCellValue("90011");
                case "empty" -> cell.setBlank();
                case "formula" -> cell.setCellFormula("9000+1");
                case "error" -> cell.setCellErrorValue(FormulaError.DIV0.getCode());
                case "unusedFormula" -> {
                    master.getRow(0).createCell(7).setCellValue("extra");
                    master.getRow(1).createCell(7).setCellFormula("9000+1");
                }
                default -> throw new AssertionError();
            }
        });
        assertThat(read(bytes).ok()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {PoiIndustryMappingWorkbookReader.MASTER, PoiIndustryMappingWorkbookReader.SUMMARY,
            PoiIndustryMappingWorkbookReader.REVIEW})
    void 필수_탭이_없으면_적용할_수_없다(String missing) throws Exception {
        var bytes = edit(CompanyIndustryMappingFixtures.mapping(1, false, false),
                workbook -> workbook.removeSheetAt(workbook.getSheetIndex(missing)));
        assertThat(read(bytes).errors()).anyMatch(error -> error.code().equals("MISSING_SHEET") && error.sheet().equals(missing));
    }

    @Test
    void 상태_또는_확인표시_한_열만_있어도_제공된_값을_검증한다() throws Exception {
        var bytes = edit(CompanyIndustryMappingFixtures.mapping(2, false, false), workbook -> {
            var master = workbook.getSheet(PoiIndustryMappingWorkbookReader.MASTER);
            master.getRow(0).getCell(5).setCellValue("unrelated");
        });
        assertThat(read(bytes).ok()).isTrue();
        var bad = edit(bytes, workbook -> workbook.getSheet(PoiIndustryMappingWorkbookReader.MASTER)
                .getRow(1).getCell(6).setCellValue(false));
        assertThat(read(bad).ok()).isFalse();
    }

    @Test
    void 두_상태_열이_모두_없거나_확인표시가_알수없는_값이면_거절한다() throws Exception {
        var bytes = edit(CompanyIndustryMappingFixtures.mapping(1, false, false), workbook -> {
            var master = workbook.getSheet(PoiIndustryMappingWorkbookReader.MASTER);
            master.getRow(0).getCell(5).setCellValue("unrelated1");
            master.getRow(0).getCell(6).setCellValue("unrelated2");
        });
        assertThat(read(bytes).errors()).anyMatch(error -> error.code().equals("MISSING_COLUMN"));
        var unknown = edit(CompanyIndustryMappingFixtures.mapping(1, false, false), workbook -> workbook
                .getSheet(PoiIndustryMappingWorkbookReader.MASTER).getRow(1).getCell(6).setCellValue("출력금지_오타"));
        assertThat(read(unknown).ok()).isFalse();
        assertThat(read(unknown).errors().toString()).doesNotContain("출력금지_오타");
    }

    @Test
    void 후보목록의_반복과_입력_행열_한도_초과를_거절한다() throws Exception {
        var duplicate = edit(CompanyIndustryMappingFixtures.mapping(1, false, false), workbook ->
                workbook.getSheet(PoiIndustryMappingWorkbookReader.SUMMARY).getRow(1).getCell(3).setCellValue("9001 | 9001"));
        assertThat(read(duplicate).errors()).anyMatch(error -> error.code().equals("DUPLICATE_VALUE"));
        var oversized = edit(CompanyIndustryMappingFixtures.mapping(1, false, false), workbook -> {
            workbook.getSheet(PoiIndustryMappingWorkbookReader.MASTER).getRow(0).createCell(256).setCellValue("extra");
            WorkbookFixtures.row(workbook.getSheet(PoiIndustryMappingWorkbookReader.SUMMARY), 5001, "01110");
        });
        assertThat(read(oversized).errors()).extracting(error -> error.code()).contains("ROW_LIMIT", "COLUMN_LIMIT");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 10 * 1024 * 1024 + 1})
    void 비었거나_파일_크기_한도를_넘으면_안전한_오류로_거절한다(int size) {
        assertThatThrownBy(() -> read(new byte[size])).isInstanceOf(CustomException.class)
                .hasMessageNotContaining("C:\\").hasMessageNotContaining("출력금지");
    }

    @Test
    void 엑셀이_아닌_원문은_예외에_노출하지_않는다() {
        assertThatThrownBy(() -> read("출력금지_파일원문".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .isInstanceOf(CustomException.class).hasMessageNotContaining("출력금지_파일원문");
    }
}
