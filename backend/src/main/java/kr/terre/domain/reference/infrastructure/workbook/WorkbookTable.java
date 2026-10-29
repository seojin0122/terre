package kr.terre.domain.reference.infrastructure.workbook;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import kr.terre.domain.reference.model.CompanyWorkbookData.Source;
import kr.terre.domain.reference.model.WorkbookValidationError;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;

/** 엑셀의 구조와 셀 형식을 읽는다. 제목 위치와 실제 열 번호를 함께 보존한다. */
public final class WorkbookTable {
    public static final int MAX_ROWS = 5000;
    private static final Map<String, String> LEVEL_CODES = Map.ofEntries(
            Map.entry("매우높음", "VH"), Map.entry("높음", "H"), Map.entry("보통", "M"),
            Map.entry("낮음", "L"), Map.entry("매우낮음", "VL"), Map.entry("연관없음", "NA"),
            Map.entry("N/A", "NA"), Map.entry("데이터없음", "ND"), Map.entry("VH", "VH"),
            Map.entry("H", "H"), Map.entry("M", "M"), Map.entry("L", "L"), Map.entry("VL", "VL"),
            Map.entry("NA", "NA"), Map.entry("ND", "ND"));

    private final Sheet sheet;
    private final List<WorkbookValidationError> errors;
    private final List<WorkbookValidationError> warnings;
    private final DataFormatter formatter = new DataFormatter(Locale.ROOT);
    private final Map<String, Integer> columns = new LinkedHashMap<>();

    public WorkbookTable(Sheet sheet, List<WorkbookValidationError> errors, List<WorkbookValidationError> warnings) {
        this.sheet = sheet;
        this.errors = errors;
        this.warnings = warnings;
        Row header = sheet.getRow(0);
        if (header != null) {
            for (Cell cell : header) {
                String name = text(header, cell.getColumnIndex());
                if (!name.isEmpty() && columns.putIfAbsent(name, cell.getColumnIndex() + 1) != null) {
                    error(header, cell.getColumnIndex(), "", "DUPLICATE_COLUMN", "같은 열 이름이 두 번 나옵니다");
                }
            }
        }
        if (sheet.getLastRowNum() > MAX_ROWS) {
            errors.add(new WorkbookValidationError(name(), MAX_ROWS + 2, 0, "", "ROW_LIMIT", "읽을 수 있는 최대 행 수를 넘었습니다"));
        }
    }

    public String name() {
        return sheet.getSheetName();
    }

    public int lastRow() {
        return Math.min(sheet.getLastRowNum(), MAX_ROWS);
    }

    public Row row(int index) {
        return sheet.getRow(index);
    }

    public List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        for (int i = 1; i <= lastRow(); i++) {
            Row row = row(i);
            if (row != null) {
                for (Cell cell : row) {
                    if (!formatter.formatCellValue(cell).isBlank()) {
                        rows.add(row);
                        break;
                    }
                }
            }
        }
        return rows;
    }

    public boolean require(String... names) {
        boolean complete = true;
        for (String name : names) {
            if (!columns.containsKey(name)) {
                errors.add(new WorkbookValidationError(name(), 1, 0, name, "MISSING_COLUMN", "필수 열이 없습니다"));
                complete = false;
            }
        }
        return complete;
    }

    public boolean hasColumn(String name) {
        return columns.containsKey(name);
    }

    public String starting(String prefix) {
        List<Integer> matches = columns.entrySet().stream().filter(entry -> entry.getKey().startsWith(prefix))
                .map(Map.Entry::getValue).distinct().toList();
        if (matches.isEmpty()) {
            return null;
        }
        for (int index = 1; index < matches.size(); index++) {
            errors.add(new WorkbookValidationError(name(), 1, matches.get(index), prefix,
                    "DUPLICATE_COLUMN", "같은 의미의 열이 두 번 나옵니다"));
        }
        // 원본 제목의 괄호 안 설명 대신 정해진 이름으로 값을 읽고 오류를 안내한다.
        columns.put(prefix, matches.get(0));
        return prefix;
    }

    public String get(Row row, String name) {
        Integer column = columns.get(name);
        return column == null ? "" : text(row, column - 1);
    }

    public String optional(Row row, String name) {
        return nullable(get(row, name));
    }

    public String digits(Row row, String name, int width) {
        Integer column = columns.get(name);
        Cell cell = row == null || column == null ? null : row.getCell(column - 1);
        if (cell != null && cell.getCellType() == CellType.NUMERIC) {
            Integer value = integer(row, name);
            return value == null ? "" : digits(value.toString(), width);
        }
        return digits(get(row, name), width);
    }

    public String text(Row row, int column) {
        Cell cell = row == null ? null : row.getCell(column);
        if (cell == null) {
            return "";
        }
        if (cell.getCellType() == CellType.ERROR || cell.getCellType() == CellType.FORMULA) {
            error(row, column, "", "INVALID_CELL", "수식이나 오류 셀 대신 값을 입력해 주세요");
            return "";
        }
        return formatter.formatCellValue(cell).trim();
    }

    public Integer integer(Row row, String column) {
        Integer index = columns.get(column);
        return index == null ? null : integer(row, index - 1, column, false);
    }

    public Integer integer(Row row, int column) {
        return integer(row, column, "점수", true);
    }

    private Integer integer(Row row, int column, String columnName, boolean required) {
        Cell cell = row == null ? null : row.getCell(column);
        try {
            if (cell != null && cell.getCellType() == CellType.NUMERIC) {
                return BigDecimal.valueOf(cell.getNumericCellValue()).intValueExact();
            }
            String value = text(row, column);
            if (value.isEmpty() && !required) {
                return null;
            }
            return new BigDecimal(value).intValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            error(row, column, columnName, "INVALID_NUMBER", required ? "점수는 정수여야 합니다" : "정수를 입력해 주세요");
            return null;
        }
    }

    public Map<String, Integer> pressureColumns() {
        Map<String, Integer> pressures = new LinkedHashMap<>();
        columns.forEach((name, index) -> {
            if (name.matches("P\\d{2}.*")) {
                String code = name.substring(0, 3);
                if (!code.matches("P(?:0[1-9]|1[0-3])")) {
                    errors.add(new WorkbookValidationError(name(), 1, index, code, "INVALID_COLUMN", "압력 열은 P01부터 P13까지여야 합니다"));
                } else if (pressures.putIfAbsent(code, index) != null) {
                    errors.add(new WorkbookValidationError(name(), 1, index, code, "DUPLICATE_COLUMN", "같은 압력 열이 두 번 나옵니다"));
                }
            }
        });
        for (int i = 1; i <= 13; i++) {
            String code = String.format(Locale.ROOT, "P%02d", i);
            if (!pressures.containsKey(code)) {
                errors.add(new WorkbookValidationError(name(), 1, 0, code, "MISSING_COLUMN", "필수 압력 열이 없습니다"));
            }
        }
        columns.putAll(pressures);
        return pressures;
    }

    public Map<String, String> levels(Row row, Map<String, Integer> pressureColumns) {
        Map<String, String> values = new LinkedHashMap<>();
        pressureColumns.forEach((code, column) -> {
            String raw = text(row, column - 1);
            values.put(code, raw.isEmpty() ? "NA" : levelCode(raw));
        });
        return values;
    }

    public Source source(Row row) {
        return new Source(name(), row.getRowNum() + 1, columns);
    }

    public void problem(Row row, String column, String code, String message) {
        errors.add(row == null ? new WorkbookValidationError(name(), 0, 0, column, code, message)
                : source(row).problem(column, code, message));
    }

    public void error(Row row, int column, String name, String code, String message) {
        errors.add(new WorkbookValidationError(name(), row == null ? 1 : row.getRowNum() + 1, column + 1, name, code, message));
    }

    public void warning(Row row, String column, String code, String message) {
        warnings.add(row == null ? new WorkbookValidationError(name(), 0, 0, column, code, message)
                : source(row).problem(column, code, message));
    }

    public String firstValue(String column) {
        String first = null;
        for (Row row : rows()) {
            String value = get(row, column);
            if (first == null && !value.isEmpty()) {
                first = value;
            }
        }
        return first;
    }

    public LocalDate firstDate(String column) {
        LocalDate first = null;
        for (Row row : rows()) {
            LocalDate date = date(row, column);
            if (first == null) {
                first = date;
            }
        }
        return first;
    }

    public LocalDate date(Row row, String column) {
        Integer index = columns.get(column);
        Cell cell = index == null ? null : row.getCell(index - 1);
        if (cell == null) {
            return null;
        }
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate();
        }
        String value = get(row, column);
        if (value.isEmpty()) {
            return null;
        }
        for (String pattern : List.of("uuuu-M-d", "M/d/uu")) {
            try {
                return LocalDate.parse(value.replace('.', '-'), DateTimeFormatter.ofPattern(pattern)
                        .withResolverStyle(ResolverStyle.STRICT));
            } catch (DateTimeParseException ignored) {
                // 다음 날짜 형식을 확인한다.
            }
        }
        problem(row, column, "INVALID_DATE", "기준일은 올바른 날짜여야 합니다");
        return null;
    }

    public static String compact(String value) {
        return value.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    public static String levelCode(String value) {
        return LEVEL_CODES.getOrDefault(compact(value), "");
    }

    private static String digits(String value, int width) {
        String code = value.endsWith(".0") ? value.substring(0, value.length() - 2) : value;
        return code.matches("\\d+") && code.length() < width ? "0".repeat(width - code.length()) + code : code;
    }

    public static String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
