package kr.terre.renewal.material.extract;

import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Excel 을 흘려 읽는다. 내보내기 파일에는 값 없이 서식만 있는 칸이 수십만 개라, 통째로 메모리에 올리지 않고 값이 있는 칸만 남긴다.
 * 수식은 저장된 결과를 읽는다. 숫자는 저장된 값 그대로(표시 형식으로 반올림하지 않는다) 읽는다.
 */
public final class WorkbookCells {

    /** 칸 하나. text 는 화면과 대조에 쓰는 글자, num 은 숫자 칸일 때만 있다 */
    public record Cell(String text, BigDecimal num) {
    }

    /** 시트 하나의 값이 있는 칸들. 행 · 열 번호는 1 부터 센다 */
    public static final class Sheet {
        private final TreeMap<Integer, TreeMap<Integer, Cell>> rows = new TreeMap<>();

        void put(int row, int col, Cell cell) {
            rows.computeIfAbsent(row, r -> new TreeMap<>()).put(col, cell);
        }

        public Cell cell(int row, int col) {
            Map<Integer, Cell> r = rows.get(row);
            return r == null ? null : r.get(col);
        }

        public String text(int row, int col) {
            Cell c = cell(row, col);
            return c == null ? null : c.text();
        }

        public Map<Integer, Cell> row(int row) {
            return rows.getOrDefault(row, new TreeMap<>());
        }

        /** from 행부터 col 열이 비어 있지 않은 행 번호들 */
        public List<Integer> rowsWithValue(int col, int from) {
            return rows.tailMap(from, true).entrySet().stream().filter(e -> {
                Cell c = e.getValue().get(col);
                return c != null && c.text() != null && !c.text().isBlank();
            }).map(Map.Entry::getKey).toList();
        }
    }

    private WorkbookCells() {
    }

    public static String ref(int row, int col) {
        return CellReference.convertNumToColString(col - 1) + row;
    }

    /** 찾는 시트만 읽는다. 없는 시트는 결과에 없다 */
    public static Map<String, Sheet> scan(Path file, Set<String> wanted) throws ExtractionFailed {
        Map<String, Sheet> found = new HashMap<>();
        try (OPCPackage pkg = OPCPackage.open(file.toFile(), PackageAccess.READ)) {
            XSSFReader reader = new XSSFReader(pkg);
            ReadOnlySharedStringsTable strings = new ReadOnlySharedStringsTable(pkg);
            StylesTable styles = reader.getStylesTable();
            XSSFReader.SheetIterator sheets = (XSSFReader.SheetIterator) reader.getSheetsData();
            while (sheets.hasNext()) {
                try (InputStream in = sheets.next()) {
                    String name = sheets.getSheetName();
                    if (!wanted.contains(name)) continue;
                    Sheet sheet = new Sheet();
                    XMLReader xml = XMLHelper.newXMLReader();
                    xml.setContentHandler(new Handler(sheet, strings, styles));
                    xml.parse(new InputSource(in));
                    found.put(name, sheet);
                }
            }
        } catch (Exception e) {
            throw new ExtractionFailed("Excel 파일을 읽지 못했습니다. 올바른 내보내기 파일인지 확인해 주세요", e);
        }
        return found;
    }

    /** 칸 하나를 다시 읽는다(원본 위치 확인) */
    public static String read(Path file, String sheetName, String cellRef) throws ExtractionFailed {
        Sheet sheet = scan(file, Set.of(sheetName)).get(sheetName);
        if (sheet == null) throw new ExtractionFailed("원본에서 시트를 찾지 못했습니다");
        CellReference ref = new CellReference(cellRef);
        return sheet.text(ref.getRow() + 1, ref.getCol() + 1);
    }

    private static final class Handler extends DefaultHandler {
        private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        private final Sheet sheet;
        private final ReadOnlySharedStringsTable strings;
        private final StylesTable styles;
        private final StringBuilder chars = new StringBuilder();
        private final StringBuilder inline = new StringBuilder();
        private boolean inValue, inInlineText;
        private int row, col, style;
        private String type;
        private String value;

        Handler(Sheet sheet, ReadOnlySharedStringsTable strings, StylesTable styles) {
            this.sheet = sheet;
            this.strings = strings;
            this.styles = styles;
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attrs) {
            String name = localName.isEmpty() ? qName : localName;
            switch (name) {
                case "c" -> {
                    CellReference ref = new CellReference(attrs.getValue("r"));
                    row = ref.getRow() + 1;
                    col = ref.getCol() + 1;
                    type = attrs.getValue("t");
                    String s = attrs.getValue("s");
                    style = s == null ? -1 : Integer.parseInt(s);
                    value = null;
                    inline.setLength(0);
                }
                case "v" -> {
                    inValue = true;
                    chars.setLength(0);
                }
                case "t" -> {
                    if ("inlineStr".equals(type)) inInlineText = true;
                }
                default -> {
                }
            }
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            if (inValue) chars.append(ch, start, length);
            if (inInlineText) inline.append(ch, start, length);
        }

        @Override
        public void endElement(String uri, String localName, String qName) {
            String name = localName.isEmpty() ? qName : localName;
            switch (name) {
                case "v" -> {
                    inValue = false;
                    value = chars.toString();
                }
                case "t" -> inInlineText = false;
                case "c" -> {
                    Cell cell = cell();
                    if (cell != null) sheet.put(row, col, cell);
                }
                default -> {
                }
            }
        }

        private Cell cell() {
            if ("inlineStr".equals(type)) return inline.isEmpty() ? null : new Cell(inline.toString(), null);
            if (value == null || value.isEmpty()) return null;
            if (type == null || "n".equals(type)) return number();
            return switch (type) {
                case "s" -> {
                    String s = strings.getItemAt(Integer.parseInt(value)).getString();
                    yield s == null || s.isEmpty() ? null : new Cell(s, null);
                }
                case "b" -> new Cell("1".equals(value) ? "TRUE" : "FALSE", null);
                case "e" -> new Cell(value, null);
                default -> new Cell(value, null);
            };
        }

        private Cell number() {
            BigDecimal raw;
            try {
                raw = new BigDecimal(value);
            } catch (NumberFormatException e) {
                return new Cell(value, null);
            }
            if (style >= 0 && style < styles.getNumCellStyles()) {
                XSSFCellStyle cs = styles.getStyleAt(style);
                if (cs != null && cs.getDataFormatString() != null && DateUtil.isADateFormat(cs.getDataFormat(), cs.getDataFormatString())) {
                    return new Cell(DateUtil.getLocalDateTime(raw.doubleValue()).format(DATE), null);
                }
            }
            // Excel 이 보여 주는 정밀도(15자리)로 맞춰 0.30000000000000004 같은 꼬리를 뗀다
            BigDecimal clean = raw.round(new MathContext(15));
            clean = clean.signum() == 0 ? BigDecimal.ZERO : clean.stripTrailingZeros();
            return new Cell(clean.toPlainString(), clean);
        }
    }

    /** 머리글 줄의 글자 → 열 번호. 공백과 대소문자 차이는 무시한다 */
    public static Map<String, Integer> headers(Sheet sheet, int row) {
        Map<String, Integer> out = new HashMap<>();
        Iterator<Map.Entry<Integer, Cell>> it = sheet.row(row).entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Cell> e = it.next();
            if (e.getValue().text() != null) out.putIfAbsent(normal(e.getValue().text()), e.getKey());
        }
        return out;
    }

    public static String normal(String text) {
        return text.trim().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
    }
}
