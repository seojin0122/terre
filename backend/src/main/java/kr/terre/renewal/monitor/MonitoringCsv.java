package kr.terre.renewal.monitor;

import kr.terre.renewal.common.CsvText;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 모니터링 표준 CSV 읽기(기능명세 29행: 지점 또는 항목, 연월, 측정값).
 * <ul>
 *   <li>머리줄: '항목'(또는 '지점', 'KPI') · '연월' · '측정값' 칸. 순서는 자유, 다른 칸은 무시</li>
 *   <li>항목: 이 프로젝트에 등록한 KPI 이름과 같아야 한다(지점마다 따로 보는 값은 지점 이름을 넣은 KPI 로 등록한다)</li>
 *   <li>연월: 2026-10 · 2026.10 · 2026/10 · 202610</li>
 *   <li>측정값: 숫자(천 단위 쉼표 가능)</li>
 *   <li>한 파일에 같은 항목 · 연월이 두 번 나오면 틀린 행이다. 저장된 같은 달 값은 새 값으로 고친다</li>
 * </ul>
 * 틀린 행이 하나라도 있으면 아무것도 저장하지 않는다(종 관측 기록 CSV 와 같은 규칙).
 */
final class MonitoringCsv {

    static final int MAX_ROWS = 50_000;
    static final int MAX_ERRORS = 50;
    private static final Pattern MONTH = Pattern.compile("^(\\d{4})[-./]?(\\d{1,2})$");
    private static final Pattern NUMBER = Pattern.compile("^[-+]?(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?$");

    record Row(int rowNo, long kpiId, String month, BigDecimal value) {
    }

    record RowError(int rowNo, String reason) {
    }

    record Parsed(List<Row> rows, List<RowError> errors, int errorCount) {
        boolean ok() {
            return errorCount == 0;
        }
    }

    private MonitoringCsv() {
    }

    /**
     * @param kpiByName 이 프로젝트의 KPI 이름 → 번호
     */
    static Parsed parse(byte[] bytes, Map<String, Long> kpiByName) {
        CsvText.Split split = CsvText.split(CsvText.decode(bytes));
        if (split.unclosedRow() > 0) {
            return fail(split.unclosedRow(), "따옴표(\")가 닫히지 않았습니다");
        }
        List<List<String>> lines = split.rows();
        if (lines.isEmpty()) {
            return fail(1, "빈 파일입니다");
        }
        List<String> head = lines.get(0).stream().map(h -> h.trim().replace("﻿", "")).toList();
        int item = firstOf(head, "항목", "지점", "KPI", "지점 또는 항목");
        int month = head.indexOf("연월");
        int value = head.indexOf("측정값");
        if (item < 0 || month < 0 || value < 0) {
            return fail(1, "머리줄에 '항목(또는 지점)' · '연월' · '측정값' 칸이 있어야 합니다");
        }
        List<Row> rows = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();
        int errorCount = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 1; i < lines.size(); i++) {
            List<String> cells = lines.get(i);
            int rowNo = i + 1;
            if (cells.stream().allMatch(c -> c.isBlank())) {
                continue;
            }
            if (rows.size() + errorCount >= MAX_ROWS) {
                errors.add(new RowError(rowNo, "한 파일에 " + MAX_ROWS + "행까지 올릴 수 있습니다"));
                errorCount++;
                break;
            }
            String name = cell(cells, item);
            String m = month(cell(cells, month));
            String v = cell(cells, value).replace(" ", "");
            String reason = null;
            Long kpi = kpiByName.get(name);
            if (name.isEmpty()) {
                reason = "항목(KPI 이름)이 비었습니다";
            } else if (kpi == null) {
                reason = "등록하지 않은 KPI 입니다: " + name;
            } else if (m == null) {
                reason = "연월을 2026-10 처럼 적어 주세요";
            } else if (!NUMBER.matcher(v).matches()) {
                reason = "측정값이 숫자가 아닙니다";
            } else if (!seen.add(kpi + "|" + m)) {
                reason = "같은 항목 · 연월이 이 파일에 두 번 나옵니다";
            }
            if (reason != null) {
                errorCount++;
                if (errors.size() < MAX_ERRORS) {
                    errors.add(new RowError(rowNo, reason));
                }
                continue;
            }
            rows.add(new Row(rowNo, kpi, m, new BigDecimal(v.replace(",", ""))));
        }
        if (rows.isEmpty() && errorCount == 0) {
            return fail(2, "측정값 행이 없습니다");
        }
        return new Parsed(errorCount == 0 ? rows : List.of(), errors, errorCount);
    }

    /** 연월 글자 → yyyy-MM. 틀리면 null */
    static String month(String s) {
        Matcher m = MONTH.matcher(s.trim());
        if (!m.matches()) {
            return null;
        }
        int mm = Integer.parseInt(m.group(2));
        return mm < 1 || mm > 12 ? null : m.group(1) + "-" + (mm < 10 ? "0" + mm : String.valueOf(mm));
    }

    private static int firstOf(List<String> head, String... names) {
        for (String n : names) {
            int i = head.indexOf(n);
            if (i >= 0) {
                return i;
            }
        }
        return -1;
    }

    private static String cell(List<String> cells, int i) {
        return i < cells.size() ? cells.get(i).trim() : "";
    }

    private static Parsed fail(int row, String reason) {
        return new Parsed(List.of(), List.of(new RowError(row, reason)), 1);
    }
}
