package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import kr.terre.domain.reference.application.ValidateCompanyWorkbookService;
import kr.terre.domain.reference.model.WorkbookValidationError;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class WorkbookStructureValidationTest {
    private final ValidateCompanyWorkbookService service = new ValidateCompanyWorkbookService(new PoiCompanyWorkbookReader());

    private WorkbookValidationResult validate(XSSFWorkbook workbook) throws Exception {
        return service.validate(new ByteArrayInputStream(WorkbookFixtures.bytes(workbook)));
    }

    private void sectionTitles(XSSFWorkbook workbook) {
        var sheet = workbook.getSheet("01_코드표·규칙");
        WorkbookFixtures.row(sheet, 15, "B. 수준 값");
        WorkbookFixtures.row(sheet, 24, "C. 위치 민감도");
        WorkbookFixtures.row(sheet, 30, "D. 확인 우선 그룹");
    }

    @ParameterizedTest
    @ValueSource(ints = {16, 25, 31})
    void 규칙_절이_있는데_헤더가_틀리면_그_칸을_알린다(int headerRow) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            sectionTitles(workbook);
            workbook.getSheet("01_코드표·규칙").getRow(headerRow).getCell(0).setCellValue("출력금지_헤더오타");
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anySatisfy(error -> {
                assertThat(error.code()).isEqualTo("MISSING_HEADER");
                assertThat(error.sheet()).isEqualTo("01_코드표·규칙");
                assertThat(error.row()).isEqualTo(headerRow + 1);
                assertThat(error.column()).isEqualTo(1);
                assertThat(error.message()).doesNotContain("출력금지");
            });
            assertThat(result.warnings()).noneMatch(error -> error.code().equals("MISSING_RULES"));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {16, 25, 31})
    void 절_제목_없이_데이터만_남아도_헤더_누락은_오류다(int headerRow) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            sheet.removeRow(sheet.getRow(headerRow));
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals("MISSING_HEADER")
                    && error.sheet().equals("01_코드표·규칙") && error.column() == 1);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {16, 25, 31})
    void 규칙_절과_데이터가_모두_없으면_경고_정책을_유지한다(int headerRow) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            int lastRow = headerRow == 16 ? 23 : headerRow == 25 ? 29 : 38;
            for (int row = headerRow; row <= lastRow; row++) sheet.removeRow(sheet.getRow(row));
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.warnings()).anyMatch(error -> error.code().equals("MISSING_RULES"));
        }
    }

    @ParameterizedTest
    @CsvSource({"16, 25", "16, 31", "25, 16", "25, 31", "31, 16", "31, 25"})
    void 다른_규칙절이_없어도_남은_표의_누락을_검사한다(int missingHeader, int incompleteHeader) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            int lastRow = missingHeader == 16 ? 23 : missingHeader == 25 ? 29 : 38;
            for (int row = missingHeader; row <= lastRow; row++) sheet.removeRow(sheet.getRow(row));
            sheet.removeRow(sheet.getRow(incompleteHeader + 1));
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals("INCOMPLETE_RULES")
                    && error.sheet().equals("01_코드표·규칙") && error.row() == incompleteHeader + 1 && error.column() == 1);
            assertThat(result.warnings()).anyMatch(error -> error.code().equals("MISSING_RULES"));
            assertThat(result.data().rules().levelScores()).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {16, 25, 31})
    void 두_규칙절이_없어도_유일하게_남은_표의_누락은_오류다(int incompleteHeader) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            for (int header : new int[]{16, 25, 31}) {
                if (header == incompleteHeader) continue;
                int lastRow = header == 16 ? 23 : header == 25 ? 29 : 38;
                for (int row = header; row <= lastRow; row++) sheet.removeRow(sheet.getRow(row));
            }
            sheet.removeRow(sheet.getRow(incompleteHeader + 1));
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals("INCOMPLETE_RULES")
                    && error.row() == incompleteHeader + 1 && error.column() == 1);
            assertThat(result.warnings()).anyMatch(error -> error.code().equals("MISSING_RULES"));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void 필요한_개수를_읽은_뒤에도_오타와_뒤의_중복행을_검사한다(int section) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            sectionTitles(workbook);
            var sheet = workbook.getSheet("01_코드표·규칙");
            int rowIndex = section == 0 ? 24 : section == 1 ? 30 : 39;
            if (section != 2) sheet.shiftRows(rowIndex, sheet.getLastRowNum(), 2);
            WorkbookFixtures.row(sheet, rowIndex, "출력금지_코드오타");
            if (section == 0) {
                WorkbookFixtures.row(sheet, rowIndex + 1, "매우높음", "시험", 5);
            } else if (section == 1) {
                WorkbookFixtures.row(sheet, rowIndex + 1, "높음", 3, "시험");
            } else {
                WorkbookFixtures.row(sheet, rowIndex + 1, "매우높음", "출력금지_그룹오타", "확인", "참고", "산정불가");
            }
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals("INVALID_VALUE")
                    && error.row() == rowIndex + 1 && error.column() == 1);
            assertThat(result.errors()).anyMatch(error -> error.code().equals("DUPLICATE_VALUE")
                    && error.row() == rowIndex + 2 && error.column() == 1);
            if (section == 2) {
                assertThat(result.errors()).anyMatch(error -> error.code().equals("INVALID_VALUE")
                        && error.row() == rowIndex + 2 && error.column() == 2);
            }
            assertThat(result.errors()).allMatch(error -> !error.message().contains("출력금지"));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 첫_기준일은_보존하고_뒤쪽_날짜_오류도_검사한다(boolean formula) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            int column = WorkbookFixtures.column(sheet, "ref_date");
            var cell = sheet.getRow(2).getCell(column);
            if (formula) cell.setCellFormula("1+1");
            else cell.setCellValue("2026-02-30");
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.data().refDate()).isEqualTo(LocalDate.of(2026, 10, 22));
            assertThat(result.errors()).anyMatch(error -> error.code().equals(formula ? "INVALID_CELL" : "INVALID_DATE")
                    && error.sheet().equals("02_업종-압력") && error.row() == 3 && error.column() == column + 1);
        }
    }

    @Test
    void 모든_날짜가_정상이면_첫_기준일을_대표값으로_쓴다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(2).getCell(WorkbookFixtures.column(sheet, "ref_date")).setCellValue("2026-10-23");
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().refDate()).isEqualTo(LocalDate.of(2026, 10, 22));
        }
    }

    @Test
    void 첫_날짜가_빈칸이면_다음_정상_날짜를_대표값으로_쓴다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "ref_date")).setBlank();
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().refDate()).isEqualTo(LocalDate.of(2026, 10, 22));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 첫_버전은_보존하고_뒤쪽_수식과_오류셀도_알린다(boolean formula) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            int column = WorkbookFixtures.column(sheet, "version");
            var cell = sheet.getRow(2).getCell(column);
            if (formula) cell.setCellFormula("1+1");
            else cell.setCellErrorValue(FormulaError.DIV0.getCode());
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.data().dataVersion()).isEqualTo("test-v1");
            assertThat(result.errors()).anyMatch(error -> error.code().equals("INVALID_CELL")
                    && error.sheet().equals("02_업종-압력") && error.row() == 3 && error.column() == column + 1);
        }
    }

    @Test
    void 모든_버전이_정상이면_첫_값을_대표값으로_쓴다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(2).getCell(WorkbookFixtures.column(sheet, "version")).setCellValue("test-v2");
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().dataVersion()).isEqualTo("test-v1");
        }
    }

    @Test
    void 첫_버전이_빈칸이면_다음_정상값을_대표값으로_쓴다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "version")).setBlank();
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().dataVersion()).isEqualTo("test-v1");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"location_trigger", "review_flag", "exec_available"})
    void 설명이_달라도_같은_의미의_열은_중복이다(String prefix) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet(prefix.equals("review_flag") ? "04_KSIC-ISIC연계" : "06_이슈-활동");
            int column = sheet.getRow(0).getLastCellNum();
            if (prefix.equals("exec_available")) {
                sheet.getRow(0).createCell(column).setCellValue(prefix + "(첫번째)");
                sheet.getRow(1).createCell(column).setCellValue("Y");
                sheet.getRow(2).createCell(column++).setCellValue("Y");
            }
            sheet.getRow(0).createCell(column).setCellValue(prefix + "(출력금지_두번째설명)");
            sheet.getRow(1).createCell(column).setCellValue("N");
            sheet.getRow(2).createCell(column).setCellValue("N");
            int duplicateColumn = column + 1;
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anySatisfy(error -> {
                assertThat(error.code()).isEqualTo("DUPLICATE_COLUMN");
                assertThat(error.sheet()).isEqualTo(sheet.getSheetName());
                assertThat(error.row()).isEqualTo(1);
                assertThat(error.column()).isEqualTo(duplicateColumn);
                assertThat(error.columnName()).isEqualTo(prefix);
                assertThat(error.location()).doesNotContain("출력금지");
                assertThat(error.message()).doesNotContain("출력금지");
            });
        }
    }

    @Test
    void 같은_열의_접두어를_다시_찾아도_별칭을_중복으로_보지_않는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var errors = new ArrayList<WorkbookValidationError>();
            var table = new WorkbookTable(workbook.getSheet("06_이슈-활동"), errors, new ArrayList<>());
            assertThat(table.starting("location_trigger")).isEqualTo("location_trigger");
            assertThat(table.starting("location_trigger")).isEqualTo("location_trigger");
            assertThat(errors).isEmpty();
        }
    }
}
