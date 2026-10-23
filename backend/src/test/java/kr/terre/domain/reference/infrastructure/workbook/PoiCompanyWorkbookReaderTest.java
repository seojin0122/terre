package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import kr.terre.domain.reference.application.ValidateCompanyWorkbookService;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PoiCompanyWorkbookReaderTest {
    private final ValidateCompanyWorkbookService service = new ValidateCompanyWorkbookService(new PoiCompanyWorkbookReader());

    private WorkbookValidationResult validate(XSSFWorkbook workbook) throws Exception {
        return service.validate(new ByteArrayInputStream(WorkbookFixtures.bytes(workbook)));
    }

    @Test
    void 모든_시트와_행수와_규칙을_읽고_동일_이슈의_활동을_묶는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var result = validate(workbook);
            assertThat(result.errors()).isEmpty();
            assertThat(result.warnings()).isEmpty();
            assertThat(result.ok()).isTrue();
            assertThat(result.rowCounts()).containsEntry("02_업종-압력", 2).containsEntry("04_KSIC-ISIC연계", 2)
                    .containsEntry("05_발전원(보조)", 1).containsEntry("06_이슈-활동", 2).containsEntry("07_프레임워크지표", 2);
            var data = result.data();
            assertThat(data.dataVersion()).isEqualTo("test-v1");
            assertThat(data.refDate()).isEqualTo(LocalDate.of(2026, 10, 22));
            assertThat(data.industries()).hasSize(2);
            assertThat(data.industries().get(0).code()).isEqualTo("01110");
            assertThat(data.industries().get(0).levels()).containsEntry("P01", "VH").containsEntry("P13", "NA");
            assertThat(data.industryLinks().get(0).isicCode()).isEqualTo("0111");
            assertThat(data.isics()).extracting(isic -> isic.code()).containsExactly("0111", "0112");
            assertThat(data.isics().get(0).nameEn()).isEqualTo("Test activity one");
            assertThat(data.pressures()).hasSize(13);
            assertThat(data.energySources()).hasSize(1);
            assertThat(data.issues()).hasSize(1);
            assertThat(data.activities()).hasSize(2);
            assertThat(data.indicators()).extracting(i -> i.framework()).containsExactly("TNFD", "GRI101");
            assertThat(data.rules().levelScores()).containsEntry("VH", 5);
            assertThat(data.rules().matrix().get("VH")).containsEntry("HIGH", "FIRST").containsEntry("ND", "INCALCULABLE");
        }
    }

    @Test
    void 열을_옮겨도_제목으로_찾고_오류는_옮겨진_칸을_가리킨다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.shiftColumns(0, sheet.getRow(0).getLastCellNum() - 1, 1);
            assertThat(validate(workbook).ok()).isTrue();
            int column = WorkbookFixtures.column(sheet, "P04");
            sheet.getRow(1).getCell(column).setCellValue("공개하면 안 되는 시험 값");
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anySatisfy(error -> {
                assertThat(error.sheet()).isEqualTo(sheet.getSheetName());
                assertThat(error.row()).isEqualTo(2);
                assertThat(error.column()).isEqualTo(column + 1);
                assertThat(error.columnName()).isEqualTo("P04");
                assertThat(error.location()).contains("!I2");
                assertThat(error.message()).doesNotContain("공개하면");
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"02_업종-압력", "06_이슈-활동"})
    void 필수_시트_누락을_알린다(String sheet) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.removeSheetAt(workbook.getSheetIndex(sheet));
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals("MISSING_SHEET") && error.sheet().startsWith(sheet.substring(0, 2)));
        }
    }

    @Test
    void 보조_시트_누락은_경고이며_데이터없음과_연관없음은_다르다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            for (String prefix : new String[]{"01", "04", "05", "07"}) {
                for (int i = workbook.getNumberOfSheets() - 1; i >= 0; i--) {
                    if (workbook.getSheetName(i).startsWith(prefix)) workbook.removeSheetAt(i);
                }
            }
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "P02")).setCellValue("데이터없음");
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.warnings()).hasSize(4);
            assertThat(result.data().isics()).isEmpty();
            assertThat(result.data().industryLinks()).isEmpty();
            assertThat(result.data().industries().get(0).levels()).containsEntry("P02", "ND").containsEntry("P13", "NA");
        }
    }

    @Test
    void 필수_열과_압력_열의_누락_및_중복을_검사한다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(0).getCell(1).setCellValue("ksic11_code");
            var result = validate(workbook);
            assertThat(result.errors()).extracting(e -> e.code()).contains("MISSING_COLUMN", "DUPLICATE_COLUMN");
            assertThat(result.ok()).isFalse();
        }
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(0).getCell(WorkbookFixtures.column(sheet, "P13")).setCellValue("P99 압력");
            assertThat(validate(workbook).errors()).extracting(e -> e.code()).contains("MISSING_COLUMN", "INVALID_COLUMN");
        }
    }

    @Test
    void 중복_시트와_같은_압력번호의_서로_다른_제목도_오류다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.createSheet("02_중복");
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(0).createCell(sheet.getRow(0).getLastCellNum()).setCellValue("P01 다른 제목");
            assertThat(validate(workbook).errors()).extracting(e -> e.code()).contains("DUPLICATE_SHEET", "DUPLICATE_COLUMN");
        }
    }

    @Test
    void 빈_필수_시트와_행_한도_초과는_실패다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.removeRow(sheet.getRow(1));
            sheet.removeRow(sheet.getRow(2));
            assertThat(validate(workbook).errors()).extracting(e -> e.code()).contains("EMPTY_SHEET");
        }
        try (var workbook = WorkbookFixtures.workbook()) {
            WorkbookFixtures.row(workbook.getSheet("02_업종-압력"), WorkbookTable.MAX_ROWS + 1, "시험");
            assertThat(validate(workbook).errors()).extracting(e -> e.code()).contains("ROW_LIMIT");
        }
    }

    @Test
    void 정수와_날짜의_잘못된_형식을_정확한_칸으로_알린다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "n_encore_rows")).setCellValue(1.5);
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "ref_date")).setCellValue("2026-02-30");
            var result = validate(workbook);
            assertThat(result.errors()).extracting(e -> e.code()).contains("INVALID_NUMBER", "INVALID_DATE");
            assertThat(result.errors()).allMatch(e -> e.row() == 2 && e.column() > 0);
        }
    }

    @Test
    void 점수_소수와_매트릭스의_알수없는_그룹은_오류다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            sheet.getRow(17).getCell(2).setCellValue(1.5);
            sheet.getRow(32).getCell(1).setCellValue("시험용 모르는 그룹");
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).extracting(e -> e.code()).contains("INVALID_NUMBER", "INVALID_VALUE");
        }
    }

    @Test
    void 공시_근거분류_오류와_입력방식_경고를_구분한다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("07_프레임워크지표");
            sheet.getRow(1).getCell(4).setCellValue("시험용 모르는 분류");
            sheet.getRow(1).getCell(5).setCellValue("시험용 모르는 방식");
            var result = validate(workbook);
            assertThat(result.errors()).anyMatch(e -> e.columnName().equals("evidence_class"));
            assertThat(result.warnings()).anyMatch(e -> e.code().equals("UNKNOWN_INPUT_TYPE"));
        }
    }

    @Test
    void 수식과_오류셀은_실행하지_않고_위치를_알린다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.getSheet("02_업종-압력").getRow(1).getCell(4).setCellFormula("1+1");
            assertThat(validate(workbook).errors()).anyMatch(e -> e.code().equals("INVALID_CELL") && e.location().contains("!E2"));
        }
    }

    @Test
    void 손상된_파일은_기존_공통예외로_바꾼다() {
        assertThatThrownBy(() -> service.validate(new ByteArrayInputStream(new byte[]{1, 2, 3})))
                .isInstanceOfSatisfying(CustomException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMPANY_WORKBOOK_UNREADABLE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026.10.22", "10/22/26"})
    void 참고_구현의_날짜_형식도_지원한다(String value) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "ref_date")).setCellValue(value);
            assertThat(validate(workbook).data().refDate()).isEqualTo(LocalDate.of(2026, 10, 22));
        }
    }

    @Test
    void 엑셀_날짜셀도_읽는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            var date = sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "ref_date"));
            date.setCellValue(LocalDate.of(2026, 10, 22));
            var style = workbook.createCellStyle();
            style.setDataFormat((short) 14);
            date.setCellStyle(style);
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().refDate()).isEqualTo(LocalDate.of(2026, 10, 22));
        }
    }

    @Test
    void 업종과_발전원의_없는_연결코드를_검사한다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.getSheet("04_KSIC-ISIC연계").getRow(1).getCell(0).setCellValue("99999");
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "energy_source_id_auto")).setCellValue("NONE");
            assertThat(validate(workbook).errors()).filteredOn(e -> e.code().equals("UNKNOWN_REFERENCE")).hasSize(2);
        }
    }

    @Test
    void 같은_공시기준의_근거코드는_중복될_수_없다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("07_프레임워크지표");
            sheet.getRow(2).getCell(0).setCellValue("TNFD");
            sheet.getRow(2).getCell(2).setCellValue("EVID01");
            assertThat(validate(workbook).errors()).anyMatch(e -> e.code().equals("DUPLICATE_VALUE") && e.location().contains("!C3"));
        }
    }

    @Test
    void 읽은_기준표의_바뀐_점수를_그대로_보존한다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.getSheet("01_코드표·규칙").getRow(17).getCell(2).setCellValue(42);
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().rules().levelScores()).containsEntry("VH", 42);
        }
    }

    @Test
    void 구형_엑셀은_확장자와_무관하게_공통오류로_거절한다() throws Exception {
        try (var workbook = new org.apache.poi.hssf.usermodel.HSSFWorkbook()) {
            var output = new java.io.ByteArrayOutputStream();
            workbook.write(output);
            assertThatThrownBy(() -> service.validate(new ByteArrayInputStream(output.toByteArray())))
                    .isInstanceOfSatisfying(CustomException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMPANY_WORKBOOK_UNREADABLE));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"n_encore_rows", "level_score", "location_score"})
    void 표시형식으로_숨긴_소수도_원시_숫자로_검증한다(String target) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet(target.equals("n_encore_rows") ? "02_업종-압력" : "01_코드표·규칙");
            int row = target.equals("n_encore_rows") ? 1 : target.equals("level_score") ? 17 : 26;
            int column = target.equals("n_encore_rows") ? WorkbookFixtures.column(sheet, target)
                    : target.equals("level_score") ? 2 : 1;
            var cell = sheet.getRow(row).getCell(column);
            cell.setCellValue(1.5);
            var style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat("0"));
            cell.setCellStyle(style);

            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anySatisfy(error -> {
                assertThat(error.code()).isEqualTo("INVALID_NUMBER");
                assertThat(error.sheet()).isEqualTo(sheet.getSheetName());
                assertThat(error.row()).isEqualTo(row + 1);
                assertThat(error.column()).isEqualTo(column + 1);
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"0%", "0.00E+00"})
    void 정수는_표시형식에_관계없이_원래_숫자로_읽는다(String format) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            var cell = sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "n_encore_rows"));
            cell.setCellValue(12345);
            var style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat(format));
            cell.setCellStyle(style);
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().industries().get(0).encoreRows()).isEqualTo(12345);
        }
    }

    @ParameterizedTest
    @ValueSource(doubles = {2147483647.4, 2147483648.0})
    void 정수_범위도_표시문자열에_의존하지_않고_검증한다(double value) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            var cell = sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "n_encore_rows"));
            cell.setCellValue(value);
            var style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat("0"));
            cell.setCellStyle(style);
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals("INVALID_NUMBER")
                    && error.columnName().equals("n_encore_rows"));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 7})
    void 압력코드_오타의_칸을_알리고_뒤의_정상_행도_읽는다(int row) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.getSheet("01_코드표·규칙").getRow(row).getCell(0).setCellValue("P1");
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anySatisfy(error -> {
                assertThat(error.code()).isEqualTo("INVALID_VALUE");
                assertThat(error.sheet()).isEqualTo("01_코드표·규칙");
                assertThat(error.row()).isEqualTo(row + 1);
                assertThat(error.column()).isEqualTo(1);
            });
            assertThat(result.data().pressures()).hasSize(12);
            assertThat(result.data().pressures()).extracting(pressure -> pressure.code()).contains("P13");
            assertThat(result.data().rules().levelScores()).hasSize(7);
        }
    }

    @Test
    void 압력표_다음_절의_제목은_잘못된_코드로_취급하지_않는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            WorkbookFixtures.row(workbook.getSheet("01_코드표·규칙"), 15, "B. 수준 값");
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().pressures()).hasSize(13);
            assertThat(result.data().rules().levelScores()).hasSize(7);
        }
    }

    @Test
    void 압력표가_비어_있으면_정상_대조표로_취급하지_않는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            for (int row = 2; row <= 14; row++) {
                sheet.removeRow(sheet.getRow(row));
            }
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals("EMPTY_TABLE") && error.location().contains("!A2"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"압력IDD", ""})
    void 압력표_헤더의_오타나_삭제는_시트_오류로_알린다(String header) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var row = workbook.getSheet("01_코드표·규칙").getRow(1);
            if (header.isEmpty()) {
                row.removeCell(row.getCell(0));
            } else {
                row.getCell(0).setCellValue(header);
            }
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).filteredOn(error -> error.code().equals("MISSING_HEADER")).singleElement().satisfies(error -> {
                assertThat(error.location()).isEqualTo("01_코드표·규칙");
                assertThat(error.row()).isZero();
                assertThat(error.column()).isZero();
                assertThat(error.columnName()).isEqualTo("압력ID");
            });
            assertThat(result.data().pressures()).isEmpty();
            assertThat(result.data().rules().levelScores()).hasSize(7);
            assertThat(result.data().rules().locationScores()).hasSize(4);
            assertThat(result.data().rules().matrix()).hasSize(7);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"selet", "automatic", "selection", "nonee", "select(시험 설명", "none 시험 설명", "none(시험 설명)뒤값"})
    void 잘못된_발전원_처리방식은_none으로_바꾸지_않고_셀_오류로_알린다(String mode) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "energy_source_mode")).setCellValue(mode);
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).singleElement().satisfies(error -> {
                assertThat(error.code()).isEqualTo("INVALID_VALUE");
                assertThat(error.location()).isEqualTo("02_업종-압력!S2 (energy_source_mode)");
                assertThat(error.message()).doesNotContain(mode);
            });
            assertThat(result.data().industries().get(0).energyMode()).isNull();
        }
    }

    @ParameterizedTest
    @CsvSource({"auto, auto", "select, select", "none, none", "auto(시험 설명), auto",
            "select (시험 설명), select", "none(확인필요), none", "' AUTO ', auto", "' SELECT (시험 설명) ', select"})
    void 허용된_발전원_처리방식과_괄호_설명만_정규화한다(String mode, String expected) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "energy_source_mode")).setCellValue(mode);
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.errors()).isEmpty();
            assertThat(result.warnings()).isEmpty();
            assertThat(result.data().industries().get(0).energyMode()).isEqualTo(expected);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void 발전원_처리방식의_빈칸은_값없음으로_유지한다(String mode) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "energy_source_mode")).setCellValue(mode);
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().industries().get(0).energyMode()).isNull();
        }
    }
}
