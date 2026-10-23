package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import kr.terre.domain.reference.application.ValidateCompanyWorkbookService;
import kr.terre.domain.reference.model.CompanyWorkbookData;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IndustryIsicWorkbookTest {
    private final ValidateCompanyWorkbookService service = new ValidateCompanyWorkbookService(new PoiCompanyWorkbookReader());

    private WorkbookValidationResult validate(XSSFWorkbook workbook) throws Exception {
        return service.validate(new ByteArrayInputStream(WorkbookFixtures.bytes(workbook)));
    }

    private Sheet links(XSSFWorkbook workbook) {
        var sheet = workbook.getSheet("04_KSIC-ISIC연계");
        for (int row = sheet.getLastRowNum(); row >= 0; row--) {
            if (sheet.getRow(row) != null) sheet.removeRow(sheet.getRow(row));
        }
        WorkbookFixtures.row(sheet, 0, "ksic11_code", "isic4_code", "isic4_name_ko", "isic4_name_en",
                "encore_match", "encore_row_id", "version", "ref_date", "review_flag(복수 ISIC 대응)");
        WorkbookFixtures.row(sheet, 1, 1110, 111, "시험 국제 업종 1", "Test activity one", "exact", "R01", "link-v1", "2026-10-20", "출력금지_구형플래그");
        WorkbookFixtures.row(sheet, 2, "01110", "0112", "시험 국제 업종 2", "Test activity two", "partial", "R02", "link-v2", "2026.10.21", "N");
        return sheet;
    }

    @Test
    void 다대다_연결은_유지하고_국제업종은_빈_이름을_보완하여_한_건씩_정규화한다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = links(workbook);
            sheet.getRow(1).getCell(2).setBlank();
            WorkbookFixtures.row(sheet, 3, "35119", "0111", "시험 국제 업종 1", null, "exact", "R03", "link-v3", "10/23/26", "N");
            WorkbookFixtures.row(sheet, 4, "35119", "0112", null, null, null, null, null, null, "N");
            var result = validate(workbook);
            assertThat(result.errors()).isEmpty();
            assertThat(result.warnings()).isEmpty();
            assertThat(result.data().isics()).extracting(CompanyWorkbookData.Isic::code).containsExactly("0111", "0112");
            var isic = result.data().isics().get(0);
            assertThat(isic.nameKo()).isEqualTo("시험 국제 업종 1");
            assertThat(isic.nameEn()).isEqualTo("Test activity one");
            assertThat(result.data().industryLinks()).extracting(link -> link.ksicCode() + ":" + link.isicCode())
                    .containsExactly("01110:0111", "01110:0112", "35119:0111", "35119:0112");
            var first = result.data().industryLinks().get(0);
            assertThat(first.encoreMatch()).isEqualTo("exact");
            assertThat(first.encoreRowId()).isEqualTo("R01");
            assertThat(first.version()).isEqualTo("link-v1");
            assertThat(first.refDate()).isEqualTo(LocalDate.of(2026, 10, 20));
            assertThat(first.source().row()).isEqualTo(2);
            assertThat(first.source().columns()).containsEntry("encore_match", 5).containsEntry("ref_date", 8);
            assertThat(result.data().industryLinks()).extracting(CompanyWorkbookData.IndustryLink::version)
                    .containsExactly("link-v1", "link-v2", "link-v3", null);
            assertThat(result.data().industryLinks()).extracting(CompanyWorkbookData.IndustryLink::refDate)
                    .containsExactly(LocalDate.of(2026, 10, 20), LocalDate.of(2026, 10, 21), LocalDate.of(2026, 10, 23), null);
            assertThat(result.data().dataVersion()).isEqualTo("test-v1");
            assertThat(result.data().refDate()).isEqualTo(LocalDate.of(2026, 10, 22));
            assertThatThrownBy(() -> result.data().isics().clear()).isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"isic4_name_ko", "isic4_name_en"})
    void 같은_국제업종의_다른_이름은_뒤의_셀을_알리고_원문을_노출하지_않는다(String nameColumn) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = links(workbook);
            WorkbookFixtures.row(sheet, 3, "35119", "0111", "시험 국제 업종 1", "Test activity one");
            int column = WorkbookFixtures.column(sheet, nameColumn);
            sheet.getRow(3).getCell(column).setCellValue("출력금지_충돌이름");
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).singleElement().satisfies(error -> {
                assertThat(error.code()).isEqualTo("INCONSISTENT_ISIC");
                assertThat(error.sheet()).isEqualTo(sheet.getSheetName());
                assertThat(error.row()).isEqualTo(4);
                assertThat(error.column()).isEqualTo(column + 1);
                assertThat(error.columnName()).isEqualTo(nameColumn);
                assertThat(error.message()).doesNotContain("출력금지_충돌이름");
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"encore_match,20", "encore_row_id,40", "version,40", "isic4_name_ko,300", "isic4_name_en,500"})
    void 새_테이블_문자열_길이_경계는_허용하고_초과는_해당_셀에서_거절한다(String name, int limit) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = links(workbook);
            int column = WorkbookFixtures.column(sheet, name);
            var cell = sheet.getRow(1).getCell(column);
            cell.setCellValue("x".repeat(limit));
            assertThat(validate(workbook).ok()).isTrue();
            cell.setCellValue("x".repeat(limit + 1));
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anySatisfy(error -> {
                assertThat(error.code()).isEqualTo("INVALID_VALUE");
                assertThat(error.row()).isEqualTo(2);
                assertThat(error.column()).isEqualTo(column + 1);
                assertThat(error.columnName()).isEqualTo(name);
                assertThat(error.message()).doesNotContain("x".repeat(limit + 1));
            });
        }
    }

    @Test
    void 선택_열이_없으면_null로_보존하고_업종_요약_문자열로_연결을_유추하지_않는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = links(workbook);
            WorkbookFixtures.row(sheet, 0, "isic4_code", "ksic11_code");
            WorkbookFixtures.row(sheet, 1, 111, 1110);
            sheet.removeRow(sheet.getRow(2));
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().isics()).singleElement().satisfies(isic -> {
                assertThat(isic.code()).isEqualTo("0111");
                assertThat(isic.nameKo()).isNull();
                assertThat(isic.nameEn()).isNull();
            });
            assertThat(result.data().industryLinks()).singleElement().satisfies(link -> {
                assertThat(link.ksicCode()).isEqualTo("01110");
                assertThat(link.encoreMatch()).isNull();
                assertThat(link.encoreRowId()).isNull();
                assertThat(link.version()).isNull();
                assertThat(link.refDate()).isNull();
            });
            workbook.removeSheetAt(workbook.getSheetIndex(sheet));
            var missing = validate(workbook);
            assertThat(missing.ok()).isTrue();
            assertThat(missing.data().isics()).isEmpty();
            assertThat(missing.data().industryLinks()).isEmpty();
            assertThat(missing.warnings()).anyMatch(error -> error.code().equals("MISSING_SHEET") && error.sheet().equals("04_"));
        }
    }

    @Test
    void 열을_재배열해도_연결_메타데이터와_날짜셀을_제목으로_읽는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = links(workbook);
            sheet.shiftColumns(0, sheet.getRow(0).getLastCellNum() - 1, 2);
            var date = sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "ref_date"));
            date.setCellValue(LocalDate.of(2026, 10, 19));
            var style = workbook.createCellStyle();
            style.setDataFormat((short) 14);
            date.setCellStyle(style);
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            var link = result.data().industryLinks().get(0);
            assertThat(link.encoreRowId()).isEqualTo("R01");
            assertThat(link.refDate()).isEqualTo(LocalDate.of(2026, 10, 19));
            assertThat(link.source().columns()).containsEntry("ksic11_code", 3).containsEntry("ref_date", 10);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-02-30", "formula", "error"})
    void 연결_기준일의_잘못된_날짜와_수식과_오류셀을_거절한다(String invalid) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = links(workbook);
            var cell = sheet.getRow(2).getCell(7);
            if (invalid.equals("formula")) cell.setCellFormula("1+1");
            else if (invalid.equals("error")) cell.setCellErrorValue(FormulaError.DIV0.getCode());
            else cell.setCellValue(invalid);
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals(invalid.startsWith("2026") ? "INVALID_DATE" : "INVALID_CELL")
                    && error.sheet().equals(sheet.getSheetName()) && error.row() == 3 && error.column() == 8);
        }
    }

    @Test
    void 새_선택_문자열_열의_수식과_오류셀도_평가하지_않는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = links(workbook);
            for (int column = 2; column <= 6; column++) {
                var cell = sheet.getRow(1).getCell(column);
                if (column % 2 == 0) cell.setCellFormula("1+1");
                else cell.setCellErrorValue(FormulaError.DIV0.getCode());
            }
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).filteredOn(error -> error.code().equals("INVALID_CELL"))
                    .extracting(error -> error.location()).containsExactly(
                            "04_KSIC-ISIC연계!C2", "04_KSIC-ISIC연계!D2", "04_KSIC-ISIC연계!E2",
                            "04_KSIC-ISIC연계!F2", "04_KSIC-ISIC연계!G2");
        }
    }
}
