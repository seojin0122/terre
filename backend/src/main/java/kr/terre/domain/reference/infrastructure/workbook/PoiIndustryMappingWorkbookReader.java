package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipInputStream;
import kr.terre.domain.reference.model.CompanyIndustryMappingReader;
import kr.terre.domain.reference.model.CompanyWorkbookData.IndustryLink;
import kr.terre.domain.reference.model.CompanyWorkbookData.Isic;
import kr.terre.domain.reference.model.IndustryMappingWorkbook;
import kr.terre.domain.reference.model.IndustryMappingWorkbook.MappingPath;
import kr.terre.domain.reference.model.WorkbookValidationError;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

/** 공식 파일의 세 탭을 읽어 기존 국제 업종·연결 모델로 변환한다. 원본 셀은 변경하지 않는다. */
@Component
public class PoiIndustryMappingWorkbookReader implements CompanyIndustryMappingReader {
    public static final String MASTER = "KSIC11_ISIC5_MASTER";
    public static final String SUMMARY = "KSIC11_SUMMARY";
    public static final String REVIEW = "REVIEW_REQUIRED";
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final int MAX_EXPANDED_BYTES = 100 * 1024 * 1024;

    @Override
    public IndustryMappingWorkbook read(InputStream input) {
        try {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length == 0 || bytes.length > MAX_BYTES) throw unreadable();
            checkExpandedSize(bytes);
            try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
                if (!(workbook instanceof XSSFWorkbook)) throw unreadable();
                return read(workbook);
            }
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            // 원본 값·경로가 들어갈 수 있는 파일·POI 예외를 밖으로 전달하지 않는다.
            throw unreadable();
        }
    }

    private static IndustryMappingWorkbook read(Workbook workbook) {
        List<WorkbookValidationError> errors = new ArrayList<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        var master = table(workbook, MASTER, errors, counts);
        var summary = table(workbook, SUMMARY, errors, counts);
        var review = table(workbook, REVIEW, errors, counts);
        Map<String, String> industries = new TreeMap<>();
        List<Isic> rawIsics = new ArrayList<>();
        Map<String, IndustryLink> links = new TreeMap<>();
        Map<String, Set<String>> candidates = new TreeMap<>();
        List<MappingPath> paths = new ArrayList<>();
        if (master != null && master.require("ksic11_code", "ksic11_name_ko", "isic4_code", "isic5_code", "isic5_title_un")) {
            if (!master.hasColumn("mapping_status") && !master.hasColumn("requires_activity_detail")) {
                master.problem(null, "mapping_status", "MISSING_COLUMN", "매핑 상태 또는 사업활동 확인 표시가 필요합니다");
            }
            Set<List<String>> seenPaths = new HashSet<>();
            for (Row row : master.rows()) {
                String ksic = digits(master, row, "ksic11_code", 5);
                String old = digits(master, row, "isic4_code", 4);
                String isic = digits(master, row, "isic5_code", 4);
                String name = master.get(row, "ksic11_name_ko");
                String title = master.get(row, "isic5_title_un");
                if (name.isBlank() || name.codePointCount(0, name.length()) > 300) {
                    master.problem(row, "ksic11_name_ko", "INVALID_VALUE", "업종명은 비어 있지 않은 300자 이내여야 합니다");
                }
                if (title.isBlank()) master.problem(row, "isic5_title_un", "REQUIRED_VALUE", "국제 업종 명칭이 필요합니다");
                if (ksic == null || old == null || isic == null) continue;
                var previousName = industries.putIfAbsent(ksic, name);
                if (previousName != null && !previousName.equals(name)) {
                    master.problem(row, "ksic11_name_ko", "INCONSISTENT_INDUSTRY", "같은 업종 코드의 명칭이 서로 다릅니다");
                }
                if (!seenPaths.add(List.of(ksic, old, isic))) {
                    master.problem(row, "isic5_code", "DUPLICATE_PATH", "같은 3단계 연계 경로가 두 번 나옵니다");
                }
                paths.add(new MappingPath(ksic, old, isic, row.getRowNum() + 1));
                candidates.computeIfAbsent(ksic, key -> new TreeSet<>()).add(isic);
                // 경로가 반복돼도 명칭 충돌 검사는 모든 원문 행에 대해 수행한다.
                rawIsics.add(new Isic(isic, null, title, master.source(row)));
                links.putIfAbsent(ksic + ":" + isic,
                        new IndustryLink(ksic, isic, null, null, null, null, master.source(row)));
            }
            for (Row row : master.rows()) {
                String ksic = digits(master, row, "ksic11_code", 5);
                if (ksic != null) checkStatus(master, row, candidates.getOrDefault(ksic, Set.of()).size());
            }
        }
        if (counts.getOrDefault(MASTER, 0) == 0 && master != null) {
            master.problem(null, "", "EMPTY_SHEET", "공식 연계 자료가 없습니다");
        }
        checkIndex(summary, candidates, false);
        checkIndex(review, candidates, true);
        return new IndustryMappingWorkbook(rawIsics, List.copyOf(links.values()),
                industries, paths, counts, errors.stream().distinct().toList()).validated();
    }

    private static void checkIndex(WorkbookTable table, Map<String, Set<String>> master, boolean onlyMultiple) {
        if (table == null || !table.require("ksic11_code", "isic5_candidate_count", "isic5_codes")) return;
        Set<String> seen = new HashSet<>();
        Set<String> expected = new HashSet<>();
        master.forEach((code, choices) -> { if (!onlyMultiple || choices.size() > 1) expected.add(code); });
        for (Row row : table.rows()) {
            String ksic = digits(table, row, "ksic11_code", 5);
            if (ksic == null) continue;
            if (!seen.add(ksic)) table.problem(row, "ksic11_code", "DUPLICATE_VALUE", "같은 업종 코드가 두 번 나옵니다");
            Integer count = table.integer(row, "isic5_candidate_count");
            Set<String> choices = master.getOrDefault(ksic, Set.of());
            if (!expected.contains(ksic) || count == null || count != choices.size()) {
                table.problem(row, "isic5_candidate_count", "CANDIDATE_MISMATCH", "후보 수·대상이 MASTER와 일치하지 않습니다");
            }
            Set<String> supplied = new TreeSet<>();
            for (String part : table.get(row, "isic5_codes").split("\\s*\\|\\s*", -1)) {
                String code = part.trim();
                if (!code.matches("[0-9]{1,4}")) {
                    table.problem(row, "isic5_codes", "INVALID_VALUE", "후보 코드는 네 자리 숫자 목록이어야 합니다");
                } else if (!supplied.add("0".repeat(4 - code.length()) + code)) {
                    table.problem(row, "isic5_codes", "DUPLICATE_VALUE", "후보 코드 목록에 같은 코드가 두 번 나옵니다");
                }
            }
            if (!supplied.equals(choices)) table.problem(row, "isic5_codes", "CANDIDATE_MISMATCH", "후보 목록이 MASTER와 일치하지 않습니다");
            checkStatus(table, row, choices.size());
        }
        if (!seen.equals(expected)) table.problem(null, "ksic11_code", "CANDIDATE_MISMATCH", "MASTER의 업종 대상이 빠지거나 추가됐습니다");
    }

    private static void checkStatus(WorkbookTable table, Row row, int size) {
        boolean multiple = size > 1;
        if (size < 1) table.problem(row, "isic5_code", "UNMAPPED", "국제 업종 후보가 필요합니다");
        if (table.hasColumn("mapping_status")) {
            String expected = multiple ? "MULTIPLE_ISIC5_CANDIDATES" : "UNAMBIGUOUS_FINAL";
            if (!table.get(row, "mapping_status").equals(expected)) {
                table.problem(row, "mapping_status", "CANDIDATE_MISMATCH", "매핑 상태가 고유 후보 수와 일치하지 않습니다");
            }
        }
        if (table.hasColumn("requires_activity_detail")) {
            String flag = table.get(row, "requires_activity_detail").toLowerCase(Locale.ROOT);
            boolean yes = Set.of("true", "yes", "y", "1").contains(flag);
            boolean no = Set.of("false", "no", "n", "0").contains(flag);
            if (!yes && !no || yes != multiple) {
                table.problem(row, "requires_activity_detail", "CANDIDATE_MISMATCH", "사업활동 확인 표시가 고유 후보 수와 일치하지 않습니다");
            }
        }
    }

    private static String digits(WorkbookTable table, Row row, String column, int width) {
        Integer index = table.source(row).columns().get(column);
        var cell = index == null ? null : row.getCell(index - 1);
        if (cell != null && cell.getCellType() == CellType.STRING
                && !cell.getStringCellValue().trim().matches("[0-9]{1," + width + "}")) {
            table.problem(row, column, "INVALID_VALUE", "코드의 숫자 형식과 자릿수를 확인하세요");
            return null;
        }
        String value = table.digits(row, column, width);
        if (!value.matches("[0-9]{" + width + "}") || (width == 4 && "0000".equals(value))) {
            table.problem(row, column, "INVALID_VALUE", "코드의 숫자 형식과 자릿수를 확인하세요");
            return null;
        }
        return value;
    }

    private static WorkbookTable table(Workbook workbook, String name, List<WorkbookValidationError> errors,
                                       Map<String, Integer> counts) {
        var sheet = workbook.getSheet(name);
        if (sheet == null) {
            errors.add(new WorkbookValidationError(name, 0, 0, "", "MISSING_SHEET", "필수 시트가 없습니다"));
            return null;
        }
        var table = new WorkbookTable(sheet, errors, new ArrayList<>());
        if (sheet.getRow(0) != null && sheet.getRow(0).getLastCellNum() > 256) {
            table.problem(null, "", "COLUMN_LIMIT", "허용한 열 수를 초과했습니다");
        }
        List<Row> rows = table.rows();
        counts.put(name, rows.size());
        for (Row row : rows) {
            if (row.getLastCellNum() > 256) table.problem(row, "", "COLUMN_LIMIT", "허용한 열 수를 초과했습니다");
            for (var cell : row) {
                if (cell.getCellType() == CellType.FORMULA || cell.getCellType() == CellType.ERROR) {
                    table.error(row, cell.getColumnIndex(), "", "INVALID_CELL", "수식이나 오류 셀 대신 값을 입력해 주세요");
                }
            }
        }
        return table;
    }

    private static void checkExpandedSize(byte[] bytes) throws Exception {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            long total = 0;
            byte[] buffer = new byte[8192];
            while (zip.getNextEntry() != null) {
                int length;
                while ((length = zip.read(buffer)) != -1) {
                    total += length;
                    if (total > MAX_EXPANDED_BYTES) throw unreadable();
                }
            }
        }
    }

    private static CustomException unreadable() {
        return new CustomException(ErrorCode.COMPANY_WORKBOOK_UNREADABLE);
    }
}
