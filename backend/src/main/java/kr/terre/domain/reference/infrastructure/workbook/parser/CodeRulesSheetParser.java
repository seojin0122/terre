package kr.terre.domain.reference.infrastructure.workbook.parser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.reference.infrastructure.workbook.WorkbookTable;
import kr.terre.domain.reference.model.CompanyWorkbookData.Pressure;
import kr.terre.domain.reference.model.CompanyWorkbookData.Rules;
import kr.terre.domain.reference.model.CompanyWorkbookData.Source;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;

/** 01 시트는 여러 표가 있어 각 표의 제목 줄을 찾아 읽는다. */
public final class CodeRulesSheetParser {
    private static final Map<String, String> LOCATIONS = Map.of("높음", "HIGH", "보통", "MID", "낮음", "LOW", "데이터없음", "ND");
    private static final Map<String, String> GROUPS = Map.of("우선확인", "FIRST", "확인", "CHECK", "참고", "REFERENCE",
            "해당없음", "NOT_RELEVANT", "산정불가", "INCALCULABLE");

    public record Result(List<Pressure> pressures, Rules rules) {}

    public Result parse(WorkbookTable table) {
        if (table == null) {
            return new Result(List.of(), Rules.empty());
        }
        List<Pressure> pressures = new ArrayList<>();
        Map<String, Integer> levels = new LinkedHashMap<>();
        Map<String, Integer> locations = new LinkedHashMap<>();
        Map<String, Map<String, String>> matrix = new LinkedHashMap<>();
        boolean pressureHeaderFound = false;
        boolean levelHeaderFound = false;
        boolean locationHeaderFound = false;
        boolean matrixHeaderFound = false;
        Row levelEvidence = null;
        Row locationEvidence = null;
        Row matrixEvidence = null;
        for (int r = 0; r <= table.lastRow(); r++) {
            var row = table.row(r);
            String a = table.text(row, 0);
            boolean levelRow = !WorkbookTable.levelCode(beforeParen(a)).isEmpty();
            // 절 제목이 생략돼도 남은 열 제목과 데이터 모양으로 표의 존재를 확인한다.
            if (levelEvidence == null && (a.matches("B[.．].*") || table.text(row, 2).equals("점수")
                    || (levelRow && numeric(table, row, 2)))) {
                levelEvidence = a.matches("B[.．].*") ? afterTitle(table, row) : row;
            }
            if (locationEvidence == null && (a.matches("C[.．].*") || table.text(row, 1).equals("점수")
                    || (LOCATIONS.containsKey(WorkbookTable.compact(a)) && numeric(table, row, 1)))) {
                locationEvidence = a.matches("C[.．].*") ? afterTitle(table, row) : row;
            }
            if (matrixEvidence == null && (a.matches("D[.．].*")
                    || (LOCATIONS.containsKey(beforeParen(table.text(row, 1)))
                    && LOCATIONS.containsKey(beforeParen(table.text(row, 2))))
                    || (levelRow && GROUPS.containsKey(beforeParen(table.text(row, 1)))))) {
                matrixEvidence = a.matches("D[.．].*") ? afterTitle(table, row) : row;
            }
            if (a.equals("압력ID")) {
                pressureHeaderFound = true;
                int count = pressures.size();
                for (int k = r + 1; k <= table.lastRow(); k++) {
                    var value = table.row(k);
                    String code = table.text(value, 0);
                    boolean noDetails = !hasDetails(table, value);
                    if (code.isEmpty() && noDetails) {
                        continue;
                    }
                    if (nextSection(table, value)) {
                        break;
                    }
                    if (!code.matches("P\\d{2}")) {
                        table.error(value, 0, "압력ID", "INVALID_VALUE", "압력 코드는 P01처럼 입력해 주세요");
                        continue;
                    }
                    pressures.add(new Pressure(code, table.text(value, 1), table.text(value, 2), table.text(value, 3),
                            new Source(table.name(), k + 1, Map.of("압력ID", 1, "압력유형(국문)", 2))));
                }
                if (pressures.size() == count) {
                    table.error(row, 0, "압력ID", "EMPTY_TABLE", "압력 데이터가 없습니다");
                }
            } else if (a.equals("저장 값")) {
                levelHeaderFound = true;
                levelEvidence = row;
                for (int k = r + 1; k <= table.lastRow(); k++) {
                    var value = table.row(k);
                    String raw = table.text(value, 0);
                    if (nextSection(table, value)) {
                        break;
                    }
                    if (raw.isEmpty()) {
                        if (hasDetails(table, value)) {
                            table.error(value, 0, "저장 값", "REQUIRED_VALUE", "압력 수준 코드가 비어 있습니다");
                        }
                        continue;
                    }
                    String code = WorkbookTable.levelCode(raw);
                    if (code.isEmpty()) {
                        table.error(value, 0, "저장 값", "INVALID_VALUE", "허용된 압력 수준이 아닙니다");
                        continue;
                    }
                    Integer score = table.integer(value, 2);
                    if (score != null && levels.putIfAbsent(code, score) != null) {
                        table.error(value, 0, "저장 값", "DUPLICATE_VALUE", "같은 수준이 두 번 나옵니다");
                    }
                }
            } else if (a.equals("값") && table.text(row, 1).equals("점수")) {
                locationHeaderFound = true;
                locationEvidence = row;
                for (int k = r + 1; k <= table.lastRow(); k++) {
                    var value = table.row(k);
                    String raw = table.text(value, 0);
                    if (nextSection(table, value)) {
                        break;
                    }
                    if (raw.isEmpty()) {
                        if (hasDetails(table, value)) {
                            table.error(value, 0, "값", "REQUIRED_VALUE", "위치 민감도 코드가 비어 있습니다");
                        }
                        continue;
                    }
                    if (raw.startsWith("분석 반경은") && !hasDetails(table, value)) {
                        continue;
                    }
                    String code = LOCATIONS.get(WorkbookTable.compact(raw));
                    if (code == null) {
                        table.error(value, 0, "값", "INVALID_VALUE", "허용된 위치 민감도가 아닙니다");
                        continue;
                    }
                    Integer score = table.integer(value, 1);
                    if (score != null && locations.putIfAbsent(code, score) != null) {
                        table.error(value, 0, "값", "DUPLICATE_VALUE", "같은 위치 민감도가 두 번 나옵니다");
                    }
                }
            } else if (a.startsWith("압력수준") && a.contains("위치")) {
                matrixHeaderFound = true;
                matrixEvidence = row;
                Map<Integer, String> columns = new LinkedHashMap<>();
                for (int c = 1; c < row.getLastCellNum(); c++) {
                    String code = LOCATIONS.get(beforeParen(table.text(row, c)));
                    if (code != null) {
                        if (columns.containsValue(code)) {
                            table.error(row, c, "위치 민감도", "DUPLICATE_COLUMN", "같은 위치 민감도 열이 두 번 나옵니다");
                        }
                        columns.put(c, code);
                    }
                }
                for (int k = r + 1; k <= table.lastRow(); k++) {
                    var value = table.row(k);
                    String raw = table.text(value, 0);
                    if (nextSection(table, value)) {
                        break;
                    }
                    if (raw.isEmpty()) {
                        if (hasDetails(table, value)) {
                            table.error(value, 0, "압력수준", "REQUIRED_VALUE", "압력 수준 코드가 비어 있습니다");
                        }
                        continue;
                    }
                    String code = WorkbookTable.levelCode(beforeParen(raw));
                    if (code.isEmpty()) {
                        table.error(value, 0, "압력수준", "INVALID_VALUE", "허용된 압력 수준이 아닙니다");
                        continue;
                    }
                    Map<String, String> groups = new LinkedHashMap<>();
                    for (var column : columns.entrySet()) {
                        String group = GROUPS.get(beforeParen(table.text(value, column.getKey())));
                        if (group == null) {
                            table.error(value, column.getKey(), "확인 우선 그룹", "INVALID_VALUE", "허용된 확인 우선 그룹이 아닙니다");
                        } else {
                            groups.put(column.getValue(), group);
                        }
                    }
                    if (matrix.putIfAbsent(code, groups) != null) {
                        table.error(value, 0, "압력수준", "DUPLICATE_VALUE", "같은 압력 수준 행이 두 번 나옵니다");
                    }
                    for (String location : LOCATIONS.values()) {
                        if (!groups.containsKey(location)) {
                            table.error(value, 0, "확인 우선 그룹", "INCOMPLETE_RULES", "확인 우선 그룹의 위치 민감도 칸이 모자랍니다");
                            break;
                        }
                    }
                }
            }
        }
        if (!pressureHeaderFound) {
            table.problem(null, "압력ID", "MISSING_HEADER", "압력표의 압력ID 제목 칸을 찾을 수 없습니다");
        }
        missingHeader(table, levelHeaderFound, levelEvidence, "저장 값");
        missingHeader(table, locationHeaderFound, locationEvidence, "값");
        missingHeader(table, matrixHeaderFound, matrixEvidence, "압력수준");
        if (levelHeaderFound && levels.size() != 7) {
            table.error(levelEvidence, 0, "저장 값", "INCOMPLETE_RULES", "수준 점수 표의 코드 구성이 완전하지 않습니다");
        }
        if (locationHeaderFound && locations.size() != LOCATIONS.size()) {
            table.error(locationEvidence, 0, "값", "INCOMPLETE_RULES", "위치 점수 표의 코드 구성이 완전하지 않습니다");
        }
        if (matrixHeaderFound && matrix.size() != 7) {
            table.error(matrixEvidence, 0, "압력수준", "INCOMPLETE_RULES", "매트릭스의 압력 수준 코드 구성이 완전하지 않습니다");
        }
        if (!levelHeaderFound || !locationHeaderFound || !matrixHeaderFound) {
            if ((!levelHeaderFound && levelEvidence == null) || (!locationHeaderFound && locationEvidence == null)
                    || (!matrixHeaderFound && matrixEvidence == null)) {
                table.warning(null, "", "MISSING_RULES", "점수와 매트릭스가 모두 갖춰지지 않아 판정 규칙을 읽지 않았습니다");
            }
            return new Result(pressures, Rules.empty());
        }
        return new Result(pressures, new Rules(levels, locations, matrix));
    }

    private static void missingHeader(WorkbookTable table, boolean found, Row evidence, String name) {
        if (!found && evidence != null) {
            table.error(evidence, 0, name, "MISSING_HEADER", "규칙 표의 제목 칸을 확인해 주세요");
        }
    }

    private static Row afterTitle(WorkbookTable table, Row title) {
        for (int index = title.getRowNum() + 1; index <= table.lastRow(); index++) {
            Row row = table.row(index);
            String value = table.text(row, 0);
            if (value.matches("[A-D][.．].*") || value.startsWith("※")) {
                break;
            }
            if (!value.isEmpty() || hasDetails(table, row)) {
                return row;
            }
        }
        return title;
    }

    private static boolean numeric(WorkbookTable table, Row row, int column) {
        var cell = row == null ? null : row.getCell(column);
        return cell != null && (cell.getCellType() == CellType.NUMERIC || table.text(row, column).matches("[+-]?\\d+"));
    }

    private static boolean hasDetails(WorkbookTable table, Row row) {
        if (row != null) {
            for (int column = 1; column < row.getLastCellNum(); column++) {
                if (!table.text(row, column).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean nextSection(WorkbookTable table, Row row) {
        String value = table.text(row, 0);
        return value.equals("압력ID") || value.equals("저장 값")
                || (value.equals("값") && table.text(row, 1).equals("점수"))
                || (value.startsWith("압력수준") && value.contains("위치"))
                || (!hasDetails(table, row) && (value.matches("[A-D][.．].*") || value.startsWith("※")));
    }

    private static String beforeParen(String value) {
        int index = value.indexOf('(');
        return WorkbookTable.compact(index < 0 ? value : value.substring(0, index));
    }
}
