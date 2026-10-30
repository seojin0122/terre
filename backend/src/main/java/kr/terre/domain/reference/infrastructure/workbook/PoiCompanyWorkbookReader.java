package kr.terre.domain.reference.infrastructure.workbook;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.disclosure.application.FrameworkService;
import kr.terre.domain.reference.infrastructure.workbook.parser.CodeRulesSheetParser;
import kr.terre.domain.reference.infrastructure.workbook.parser.EnergySourceSheetParser;
import kr.terre.domain.reference.infrastructure.workbook.parser.IndicatorSheetParser;
import kr.terre.domain.reference.infrastructure.workbook.parser.IndustryLinkSheetParser;
import kr.terre.domain.reference.infrastructure.workbook.parser.IndustryPressureSheetParser;
import kr.terre.domain.reference.infrastructure.workbook.parser.IssueActivitySheetParser;
import kr.terre.domain.reference.model.CompanyWorkbookData;
import kr.terre.domain.reference.model.CompanyWorkbookReader;
import kr.terre.domain.reference.model.WorkbookValidationError;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class PoiCompanyWorkbookReader implements CompanyWorkbookReader {
    // 등록된 공시 기준 코드를 읽어오는 서비스. 엑셀의 framework 칸을 검사할 때 쓴다.
    private final FrameworkService frameworkService;

    @Override
    public WorkbookValidationResult read(InputStream input) {
        try (Workbook workbook = WorkbookFactory.create(input)) {
            if (!(workbook instanceof XSSFWorkbook)) {
                throw new CustomException(ErrorCode.COMPANY_WORKBOOK_UNREADABLE);
            }
            List<WorkbookValidationError> errors = new ArrayList<>();
            List<WorkbookValidationError> warnings = new ArrayList<>();
            Map<String, Integer> rowCounts = new LinkedHashMap<>();
            WorkbookTable codes = table(workbook, "01", false, errors, warnings, rowCounts);
            WorkbookTable industry = table(workbook, "02", true, errors, warnings, rowCounts);
            WorkbookTable links = table(workbook, "04", false, errors, warnings, rowCounts);
            WorkbookTable energy = table(workbook, "05", false, errors, warnings, rowCounts);
            WorkbookTable issues = table(workbook, "06", true, errors, warnings, rowCounts);
            WorkbookTable indicators = table(workbook, "07", false, errors, warnings, rowCounts);
            var parsedCodes = new CodeRulesSheetParser().parse(codes);
            var parsedIssues = new IssueActivitySheetParser().parse(issues);
            var parsedLinks = new IndustryLinkSheetParser().parse(links);
            var data = new CompanyWorkbookData(industry == null ? null : industry.firstValue("version"),
                    industry == null ? null : industry.firstDate("ref_date"), parsedCodes.pressures(),
                    new IndustryPressureSheetParser().parse(industry), parsedLinks.isics(), parsedLinks.links(),
                    new EnergySourceSheetParser().parse(energy), parsedIssues.issues(), parsedIssues.activities(),
                    new IndicatorSheetParser(frameworkService.allCodes()).parse(indicators), parsedCodes.rules());
            if (industry != null && rowCounts.get(industry.name()) == 0) {
                errors.add(new WorkbookValidationError(industry.name(), 0, 0, "", "EMPTY_SHEET", "업종 데이터가 없습니다"));
            }
            if (issues != null && rowCounts.get(issues.name()) == 0) {
                errors.add(new WorkbookValidationError(issues.name(), 0, 0, "", "EMPTY_SHEET", "이슈·활동 데이터가 없습니다"));
            }
            return new WorkbookValidationResult(data, rowCounts, errors.stream().distinct().toList(), warnings);
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            // 파일 내용과 경로가 예외 응답·시작 로그에 노출되지 않도록 공통 오류로 바꾼다.
            throw new CustomException(ErrorCode.COMPANY_WORKBOOK_UNREADABLE);
        }
    }

    private WorkbookTable table(Workbook workbook, String prefix, boolean required,
                                List<WorkbookValidationError> errors, List<WorkbookValidationError> warnings,
                                Map<String, Integer> rowCounts) {
        List<org.apache.poi.ss.usermodel.Sheet> matches = new ArrayList<>();
        for (var sheet : workbook) {
            if (sheet.getSheetName().startsWith(prefix + "_")) {
                matches.add(sheet);
            }
        }
        if (matches.isEmpty()) {
            var problem = new WorkbookValidationError(prefix + "_", 0, 0, "", "MISSING_SHEET",
                    required ? "필수 시트가 없습니다" : "보조 시트가 없어 건너뛰었습니다");
            (required ? errors : warnings).add(problem);
            return null;
        }
        if (matches.size() > 1) {
            errors.add(new WorkbookValidationError(prefix + "_", 0, 0, "", "DUPLICATE_SHEET", "같은 번호의 시트가 두 개 이상입니다"));
        }
        var table = new WorkbookTable(matches.get(0), errors, warnings);
        rowCounts.put(table.name(), table.rows().size());
        return table;
    }
}
