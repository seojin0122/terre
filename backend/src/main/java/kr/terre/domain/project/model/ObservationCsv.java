package kr.terre.domain.project.model;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/** 인용된 개행을 유지하면서 논리 행을 검증한다. 파일·DB에는 접근하지 않는다. */
public final class ObservationCsv {
    public static final int MAX_ROWS = 50_000;
    public static final int MAX_ERRORS = 100;
    public enum Precision { DAY, MONTH, YEAR }
    public record Row(int rowNo, String speciesName, Double lat, Double lng, LocalDate observedOn, Precision precision) {}
    public record RowError(int row, String reason) {}
    public record Parsed(List<Row> rows, List<RowError> errors, int errorCount) {
        public boolean ok() { return errorCount == 0; }
    }
    private ObservationCsv() {}

    public static Parsed parse(byte[] bytes, LocalDate today) {
        String text;
        try { text = decode(bytes); }
        catch (CharacterCodingException e) { return rejected(1, "UTF-8 또는 CP949 CSV로 저장해 주세요."); }
        if (text.indexOf('\0') >= 0) return rejected(1, "파일에 읽을 수 없는 문자가 있습니다.");
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        var parser = new Parser(today);
        var cells = new ArrayList<String>();
        var cell = new StringBuilder();
        boolean quoted = false, closed = false;
        int row = 1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                    else { quoted = false; closed = true; }
                } else cell.append(c);
            } else if (c == ',') {
                cells.add(cell.toString()); cell.setLength(0); closed = false;
            } else if (c == '\r' || c == '\n') {
                cells.add(cell.toString()); cell.setLength(0); closed = false;
                if (!parser.record(cells, row)) return parser.result();
                cells.clear(); row++;
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
            } else if (c == '"') {
                if (cell.length() != 0 || closed) return rejected(row, "따옴표의 위치가 잘못되었습니다.");
                quoted = true;
            } else if (closed) {
                if (c != ' ' && c != '\t') return rejected(row, "닫힌 따옴표 뒤에는 쉼표나 줄바꿈이 필요합니다.");
            } else cell.append(c);
        }
        if (quoted) return rejected(row, "따옴표가 닫히지 않았습니다.");
        if (cell.length() != 0 || !cells.isEmpty() || closed) {
            cells.add(cell.toString()); parser.record(cells, row);
        }
        return parser.result();
    }

    private static String decode(byte[] bytes) throws CharacterCodingException {
        try { return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString(); }
        catch (CharacterCodingException ignored) {
            return Charset.forName("MS949").newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        }
    }
    private static Parsed rejected(int row, String reason) { return new Parsed(List.of(), List.of(new RowError(row, reason)), 1); }

    private static final class Parser {
        private final LocalDate today;
        private final List<Row> rows = new ArrayList<>();
        private final List<RowError> errors = new ArrayList<>();
        private int[] columns;
        private int dataRows, errorCount;
        Parser(LocalDate today) { this.today = today; }
        boolean record(List<String> cells, int rowNo) {
            if (columns == null) {
                String[] required = {"종명", "위도", "경도", "관측일"};
                var header = cells.stream().map(String::trim).toList();
                columns = new int[required.length];
                for (int i = 0; i < required.length; i++) {
                    columns[i] = header.indexOf(required[i]);
                    if (columns[i] < 0 || columns[i] != header.lastIndexOf(required[i])) {
                        error(1, "머리줄에 종명·위도·경도·관측일을 각각 한 번씩 넣어 주세요."); return false;
                    }
                }
                return true;
            }
            if (cells.stream().allMatch(String::isBlank)) return true;
            if (++dataRows > MAX_ROWS) { error(rowNo, "한 파일에 50000행까지 올릴 수 있습니다."); return false; }
            String name = value(cells, columns[0]), lat = value(cells, columns[1]), lng = value(cells, columns[2]);
            String day = value(cells, columns[3]);
            if (name.isEmpty() || name.length() > 200) { error(rowNo, "종명은 1~200자로 적어 주세요."); return true; }
            Double latitude = null, longitude = null;
            if (lat.isEmpty() != lng.isEmpty()) { error(rowNo, "위도와 경도는 둘 다 적거나 둘 다 비워 주세요."); return true; }
            if (!lat.isEmpty()) {
                try { latitude = Double.valueOf(lat); longitude = Double.valueOf(lng); }
                catch (NumberFormatException e) { error(rowNo, "위도·경도는 숫자로 적어 주세요."); return true; }
                if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
                        || latitude < 33 || latitude > 39 || longitude < 124 || longitude > 132) {
                    error(rowNo, "국내 위치(위도 33~39, 경도 124~132)의 유한한 좌표만 받을 수 있습니다."); return true;
                }
            }
            try {
                String normalized = day.replace('.', '-').replace('/', '-');
                LocalDate date; Precision precision;
                if (normalized.matches("[0-9]{4}-[0-9]{1,2}-[0-9]{1,2}")) {
                    String[] parts = normalized.split("-");
                    date = LocalDate.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
                    precision = Precision.DAY;
                } else if (normalized.matches("[0-9]{4}-[0-9]{1,2}")) {
                    String[] parts = normalized.split("-");
                    date = YearMonth.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])).atDay(1);
                    precision = Precision.MONTH;
                } else if (normalized.matches("[0-9]{4}")) {
                    int year = Integer.parseInt(normalized);
                    if (year < 1800) throw new IllegalArgumentException();
                    date = LocalDate.of(year, 1, 1); precision = Precision.YEAR;
                } else throw new IllegalArgumentException();
                if (date.getYear() < 1 || date.isAfter(today)) throw new IllegalArgumentException();
                rows.add(new Row(rowNo, name, latitude, longitude, date, precision));
            } catch (RuntimeException e) { error(rowNo, "관측일은 오늘까지의 실제 날짜·월·연도로 적어 주세요."); }
            return true;
        }
        void error(int row, String reason) { errorCount++; if (errors.size() < MAX_ERRORS) errors.add(new RowError(row, reason)); }
        Parsed result() {
            if (columns == null) error(1, "빈 파일입니다.");
            else if (dataRows == 0 && errorCount == 0) error(2, "기록이 한 줄도 없습니다.");
            return new Parsed(errorCount == 0 ? List.copyOf(rows) : List.of(), List.copyOf(errors), errorCount);
        }
        private String value(List<String> cells, int index) { return index < cells.size() ? cells.get(index).trim() : ""; }
    }
}
