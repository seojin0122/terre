package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayInputStream;
import kr.terre.domain.reference.application.ValidateCompanyWorkbookService;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CompanyWorkbookIntegrityTest {
    private final ValidateCompanyWorkbookService service = new ValidateCompanyWorkbookService(WorkbookFixtures.reader());

    private WorkbookValidationResult validate(XSSFWorkbook workbook) throws Exception {
        return service.validate(new ByteArrayInputStream(WorkbookFixtures.bytes(workbook)));
    }

    @ParameterizedTest
    @CsvSource({"02_업종-압력, ksic11_code, 1110.4", "04_KSIC-ISIC연계, ksic11_code, 1110.4",
            "04_KSIC-ISIC연계, isic4_code, 111.4"})
    void 코드의_소수를_정수_표시형식으로_숨겨도_거절한다(String sheetName, String column, double number) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet(sheetName);
            int index = WorkbookFixtures.column(sheet, column);
            var cell = sheet.getRow(1).getCell(index);
            cell.setCellValue(number);
            var style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat("0"));
            cell.setCellStyle(style);
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anySatisfy(error -> {
                assertThat(error.code()).isEqualTo("INVALID_NUMBER");
                assertThat(error.sheet()).isEqualTo(sheetName);
                assertThat(error.row()).isEqualTo(2);
                assertThat(error.column()).isEqualTo(index + 1);
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"02_업종-압력, ksic11_code, 1110", "04_KSIC-ISIC연계, ksic11_code, 1110",
            "04_KSIC-ISIC연계, isic4_code, 111"})
    void 정수_코드는_표시형식과_관계없이_앞자리_0을_보완한다(String sheetName, String column, double number) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet(sheetName);
            var cell = sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, column));
            cell.setCellValue(number);
            var style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat("0%"));
            cell.setCellStyle(style);
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().industries().get(0).code()).isEqualTo("01110");
            assertThat(result.data().industryLinks().get(0).ksicCode()).isEqualTo("01110");
            assertThat(result.data().industryLinks().get(0).isicCode()).isEqualTo("0111");
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {17, 26, 32})
    void 규칙표의_첫_코드가_빠지면_그_칸을_알리고_뒤의_행도_읽는다(int rowIndex) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var row = workbook.getSheet("01_코드표·규칙").getRow(rowIndex);
            row.removeCell(row.getCell(0));
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals("REQUIRED_VALUE")
                    && error.location().equals("01_코드표·규칙!A" + (rowIndex + 1)
                    + (rowIndex == 17 ? " (저장 값)" : rowIndex == 26 ? " (값)" : " (압력수준)")));
            assertThat(result.warnings()).noneMatch(error -> error.code().equals("MISSING_RULES"));
            assertThat(result.data().rules().levelScores()).hasSize(rowIndex == 17 ? 6 : 7);
            assertThat(result.data().rules().locationScores()).hasSize(rowIndex == 26 ? 3 : 4);
            assertThat(result.data().rules().matrix()).hasSize(rowIndex == 32 ? 6 : 7);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {17, 26, 32})
    void 코드가_빠진_규칙행_다음의_잘못된_값도_검사한다(int rowIndex) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            sheet.getRow(rowIndex).removeCell(sheet.getRow(rowIndex).getCell(0));
            int column = rowIndex == 17 ? 2 : 1;
            var cell = sheet.getRow(rowIndex + 1).getCell(column);
            if (rowIndex == 32) {
                cell.setCellValue("출력금지_잘못된그룹");
            } else {
                cell.setCellValue(1.5);
            }
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anySatisfy(error -> {
                assertThat(error.row()).isEqualTo(rowIndex + 2);
                assertThat(error.column()).isEqualTo(column + 1);
                assertThat(error.code()).isEqualTo(rowIndex == 32 ? "INVALID_VALUE" : "INVALID_NUMBER");
                assertThat(error.message()).doesNotContain("출력금지");
            });
        }
    }

    @Test
    void 규칙_절_자체가_없으면_기존처럼_경고하고_규칙을_비운다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            for (int row = 16; row <= 23; row++) {
                sheet.removeRow(sheet.getRow(row));
            }
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.warnings()).anyMatch(error -> error.code().equals("MISSING_RULES"));
            assertThat(result.data().rules().levelScores()).isEmpty();
        }
    }

    @Test
    void 절_제목과_각주는_규칙_데이터로_읽지_않는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            WorkbookFixtures.row(sheet, 15, "B. 수준 값");
            WorkbookFixtures.row(sheet, 24, "C. 위치 민감도");
            WorkbookFixtures.row(sheet, 30, "D. 확인 우선 그룹");
            WorkbookFixtures.row(sheet, 39, "※ 시험용 각주");
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.warnings()).isEmpty();
            assertThat(result.data().pressures()).hasSize(13);
            assertThat(result.data().rules().levelScores()).hasSize(7);
            assertThat(result.data().rules().locationScores()).hasSize(4);
            assertThat(result.data().rules().matrix()).hasSize(7);
        }
    }

    @Test
    void 위치_점수표의_분석반경_안내행은_데이터와_구분한다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            WorkbookFixtures.row(workbook.getSheet("01_코드표·규칙"), 30, "분석 반경은 시험 설정으로 관리");
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.errors()).isEmpty();
            assertThat(result.warnings()).isEmpty();
            assertThat(result.data().rules().locationScores()).hasSize(4);
            assertThat(result.data().rules().matrix()).hasSize(7);
        }
    }

    @Test
    void 분석반경_안내_뒤의_잘못된_코드와_중복행도_검사한다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            sheet.shiftRows(31, sheet.getLastRowNum(), 2);
            WorkbookFixtures.row(sheet, 30, "분석 반경은 시험 설정으로 관리");
            WorkbookFixtures.row(sheet, 31, "출력금지_잘못된코드");
            WorkbookFixtures.row(sheet, 32, "높음", 3, "시험 조건");
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).noneMatch(error -> error.row() == 31 && error.column() == 1);
            assertThat(result.errors()).anyMatch(error -> error.code().equals("INVALID_VALUE") && error.row() == 32);
            assertThat(result.errors()).anyMatch(error -> error.code().equals("DUPLICATE_VALUE") && error.row() == 33);
        }
    }

    @Test
    void 빠진_압력_정의와_그_압력을_가리키는_참조를_함께_알린다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("01_코드표·규칙");
            sheet.removeRow(sheet.getRow(3));
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.data().pressures()).hasSize(12);
            assertThat(result.errors()).anyMatch(error -> error.code().equals("INCOMPLETE_PRESSURES")
                    && error.location().equals("01_코드표·규칙"));
            assertThat(result.errors()).anyMatch(error -> error.code().equals("UNKNOWN_REFERENCE")
                    && error.location().equals("06_이슈-활동!C2 (linked_pressure_ids)"));
        }
    }

    @Test
    void 발전원_시트가_있지만_대상이_비면_참조_칸의_오류다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("05_발전원(보조)");
            sheet.removeRow(sheet.getRow(1));
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals("UNKNOWN_REFERENCE")
                    && error.location().equals("02_업종-압력!T2 (energy_source_id_auto)"));
        }
    }

    @Test
    void 발전원_시트_자체가_없으면_기존처럼_경고한다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.removeSheetAt(workbook.getSheetIndex("05_발전원(보조)"));
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.warnings()).anyMatch(error -> error.code().equals("MISSING_SHEET") && error.sheet().equals("05_"));
        }
    }

    @Test
    void 동일한_업종과_국제업종의_연결쌍은_중복이다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            WorkbookFixtures.row(workbook.getSheet("04_KSIC-ISIC연계"), 3, "01110", "0111", "시험 중복 연결", "Y");
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.code().equals("DUPLICATE_VALUE")
                    && error.location().equals("04_KSIC-ISIC연계!B4 (isic4_code)"));
        }
    }

    @Test
    void 같은_이슈의_위치조건_설명이_다르면_뒤의_칸을_알린다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.getSheet("06_이슈-활동").getRow(2).getCell(3).setCellValue("출력금지_다른조건");
            var result = validate(workbook);
            assertThat(result.ok()).isFalse();
            assertThat(result.errors()).anySatisfy(error -> {
                assertThat(error.code()).isEqualTo("INCONSISTENT_ISSUE");
                assertThat(error.location()).isEqualTo("06_이슈-활동!D3 (location_trigger)");
                assertThat(error.message()).doesNotContain("출력금지");
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"TNFDX", "GRI1010", "ESRS_E40", "CDSBX", "TNFD(시험 설명", "GRI101(시험 설명)뒤값",
            "TNFDX 참고", "GRI1010 참고", "CDSBX 참고", "CDSB 참고("})
    void 공시기준_코드_오타와_잘못된_설명은_경고하고_건너뛴다(String framework) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.getSheet("07_프레임워크지표").getRow(1).getCell(0).setCellValue(framework);
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.data().indicators()).hasSize(1);
            assertThat(result.data().indicators().get(0).framework()).isEqualTo("GRI101");
            assertThat(result.warnings()).singleElement().satisfies(error -> {
                assertThat(error.code()).isEqualTo("UNKNOWN_FRAMEWORK");
                assertThat(error.location()).isEqualTo("07_프레임워크지표!A2 (framework)");
                assertThat(error.message()).doesNotContain(framework);
            });
        }
    }

    @Test
    void 등록된_새_코드도_받아들인다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            // 준비(Given): 엑셀의 첫 지표 행 공시기준을 기존 4개(TNFD·GRI101·ESRS_E4·CDSB)에는 없는 "ISSB" 로 바꾼다.
            //    공유 service(그 4개만 아는 기준표)로는 ISSB 가 미등록이라, 이 시험 전용으로 ISSB 까지 등록된 저장소를 따로 만든다.
            workbook.getSheet("07_프레임워크지표").getRow(1).getCell(0).setCellValue("ISSB");
            var serviceWithIssb = new ValidateCompanyWorkbookService(WorkbookFixtures.reader("ISSB"));
            // 실행(When): ISSB 가 등록된 기준표로 대조표 전체를 검증한다.
            var result = serviceWithIssb.validate(new ByteArrayInputStream(WorkbookFixtures.bytes(workbook)));
            // 검증(Then): ISSB 도 등록된 기준코드이므로 하드코딩 없이 그대로 허용돼야 한다.
            assertThat(result.data().indicators()).hasSize(2);
            assertThat(result.data().indicators()).anySatisfy(i -> assertThat(i.framework()).isEqualTo("ISSB"));
            assertThat(result.warnings()).isEmpty();
        }
    }

    @Test
    void 정규화하면_같아지는_두_코드가_등록되면_모호해서_거절한다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            // 준비(Given): 이미 등록된 "ESRS_E4"와 정규화하면 똑같이 "ESRSE4"가 되는 "esrs_e4"를 하나 더 등록한다.
            //    등록 API 는 모양(대소문자·구분자)을 제한하지 않아 이런 상황이 실제로 생길 수 있다.
            workbook.getSheet("07_프레임워크지표").getRow(1).getCell(0).setCellValue("ESRS_E4");
            var serviceWithAmbiguity = new ValidateCompanyWorkbookService(WorkbookFixtures.reader("esrs_e4"));
            // 실행(When): "ESRS_E4" 행을 검증한다.
            var result = serviceWithAmbiguity.validate(new ByteArrayInputStream(WorkbookFixtures.bytes(workbook)));
            // 검증(Then): 어느 쪽 코드인지 정할 수 없으므로, 조용히 아무 쪽으로 단정하지 말고 거절해야 한다
            //    (경고 없이 엉뚱한 기준에 지표가 붙으면 안 된다).
            assertThat(result.data().indicators()).hasSize(1);
            assertThat(result.data().indicators()).noneMatch(i -> i.framework().replace("_", "").equalsIgnoreCase("ESRSE4"));
            assertThat(result.warnings()).singleElement().satisfies(warning -> {
                assertThat(warning.code()).isEqualTo("UNKNOWN_FRAMEWORK");
                assertThat(warning.location()).isEqualTo("07_프레임워크지표!A2 (framework)");
            });
        }
    }

    @Test
    void 모호한_코드는_더_짧은_다른_등록코드로_넘어가_조용히_붙지_않는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            // 준비(Given): 기본 4개(GRI101 포함)에 "GRI"(짧은 별개 코드)와 "gri_101"(GRI101과 정규화하면 같아짐)을 더 등록한다.
            //    고정 픽스처의 A3 행은 이미 "GRI 101"이다.
            var serviceWithAmbiguity = new ValidateCompanyWorkbookService(WorkbookFixtures.reader("GRI", "gri_101"));
            // 실행(When): 기본 워크북(TNFD 행 + GRI 101 행)을 검증한다.
            var result = serviceWithAmbiguity.validate(new ByteArrayInputStream(WorkbookFixtures.bytes(workbook)));
            // 검증(Then): "GRI 101"은 GRI101 키가 모호해서 거절돼야 한다. 더 짧은 "GRI" 코드로 조용히
            //    넘어가 붙으면 안 된다(그러면 경고 없이 TNFD + GRI 두 건이 남는 잘못된 결과가 된다).
            assertThat(result.data().indicators()).hasSize(1);
            assertThat(result.data().indicators()).noneMatch(i -> i.framework().equals("GRI"));
            assertThat(result.warnings()).singleElement().satisfies(warning -> {
                assertThat(warning.code()).isEqualTo("UNKNOWN_FRAMEWORK");
                assertThat(warning.location()).isEqualTo("07_프레임워크지표!A3 (framework)");
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"TNFD, TNFD", "GRI 101, GRI101", "ESRS_E4, ESRS_E4", "CDSB, CDSB",
            "TNFD(시험 설명), TNFD", "GRI 101 (시험 설명), GRI101", "ESRS·E4(시험 설명), ESRS_E4", "cdsb (시험 설명), CDSB",
            "CDSB 참고, CDSB", "TNFD 시험 안내, TNFD", "GRI 101 시험 안내, GRI101", "ESRS E4 시험 안내, ESRS_E4"})
    void 공시기준의_전체_코드와_허용된_설명을_정규화한다(String framework, String expected) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            workbook.getSheet("07_프레임워크지표").getRow(1).getCell(0).setCellValue(framework);
            var result = validate(workbook);
            assertThat(result.ok()).isTrue();
            assertThat(result.warnings()).isEmpty();
            assertThat(result.data().indicators()).hasSize(2);
            assertThat(result.data().indicators().get(0).framework()).isEqualTo(expected);
        }
    }
}
