package kr.terre.renewal.material.extract;

import kr.terre.renewal.material.extract.WorkbookCells.Cell;
import kr.terre.renewal.material.extract.WorkbookCells.Sheet;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * WWF BRF rfs_export.xlsx 읽기. 위험 유형 3개와 범주 15개의 점수(1~5)만 읽는다. 참고용이라 계산에 쓰지 않는다.
 * 2행의 코드 머리글(SPH · SRG · SRP · SRC1~15)로 열을 찾는다. 사이트 행은 Site ID 가 있는 행뿐이다. 뒤쪽 서식 칸의 값은 데이터로 보지 않는다.
 * "No impact/dependency" 는 0 이 아니라 해당 없음이다. 상세 정의서 전의 잠정 기준이다.
 */
@Component("renewalBrfWorkbookReader")
public class BrfWorkbookReader {

    public static final String MAPPING_VERSION = "brf-provisional-20261105";
    static final String RESULTS = "Scape Risk Results";
    public static final String META = "BRF_META", RISK_TYPE = "BRF_RISK_TYPE", CATEGORY = "BRF_CATEGORY";

    private static final Map<String, String> RISK_TYPES = new LinkedHashMap<>();
    private static final Map<String, String> CATEGORIES = new LinkedHashMap<>();

    static {
        RISK_TYPES.put("SPH", "물리적 위험");
        RISK_TYPES.put("SRG", "규제 미흡 위험");
        RISK_TYPES.put("SRP", "평판 위험");
        String[] names = {"Provisioning Services", "Regulating & Supporting Services - Enabling", "Regulating Services - Mitigating", "Cultural Services",
                "Application", "Scoping", "Rights, Access and Entitlements", "Institutions and Governance", "Management Instruments", "Subnational Water Law",
                "Offenses and Penalties", "Implementation Risk", "Pressures on Biodiversity", "Environmental Factors", "Socioeconomic Factors"};
        for (int i = 0; i < names.length; i++) CATEGORIES.put("SRC" + (i + 1), names[i]);
    }

    public Extraction read(Path file) throws ExtractionFailed {
        Sheet sheet = WorkbookCells.scan(file, Set.of(RESULTS)).get(RESULTS);
        if (sheet == null) throw new ExtractionFailed("WWF BRF 결과 시트(" + RESULTS + ")를 찾지 못했습니다. rfs_export.xlsx 인지 확인해 주세요");
        Map<String, Integer> codes = WorkbookCells.headers(sheet, 2);
        List<String> missing = new ArrayList<>();
        for (String code : RISK_TYPES.keySet()) if (!codes.containsKey(WorkbookCells.normal(code))) missing.add(code);
        for (String code : CATEGORIES.keySet()) if (!codes.containsKey(WorkbookCells.normal(code))) missing.add(code);
        if (!codes.containsKey(WorkbookCells.normal("Site ID"))) missing.add("Site ID");
        if (!missing.isEmpty()) throw new ExtractionFailed(RESULTS + " 시트 2행에서 찾지 못한 머리글: " + String.join(", ", missing));

        List<Integer> siteRows = sheet.rowsWithValue(codes.get(WorkbookCells.normal("Site ID")), 3);
        if (siteRows.isEmpty()) throw new ExtractionFailed(RESULTS + " 시트에 사이트 행이 없습니다");
        if (siteRows.size() > 1) throw new ExtractionFailed("사이트가 " + siteRows.size() + "개인 파일입니다. 사업장 하나의 내보내기 파일을 올려 주세요");
        int row = siteRows.get(0);

        List<ExtractedValue> values = new ArrayList<>();
        Integer siteName = codes.get(WorkbookCells.normal("Site Name"));
        if (siteName != null) values.add(meta("site_name", "BRF 사이트 이름", sheet.cell(row, siteName), WorkbookCells.ref(row, siteName)));
        addExportDate(sheet, values);

        List<String> notes = new ArrayList<>();
        int[] outOfRange = {0};
        for (Map.Entry<String, String> e : RISK_TYPES.entrySet()) {
            String header = header(sheet, codes, e.getKey());
            values.add(score(RISK_TYPE, e.getKey(), header == null ? e.getValue() : e.getValue() + " · " + header, sheet, row, codes, outOfRange));
        }
        for (Map.Entry<String, String> e : CATEGORIES.entrySet()) {
            String header = header(sheet, codes, e.getKey());
            values.add(score(CATEGORY, e.getKey(), header == null ? e.getValue() : header, sheet, row, codes, outOfRange));
        }
        notes.add("하위 지표(S1_1 등)와 데이터셋 버전 칸은 읽지 않았습니다.");
        notes.add("No impact/dependency 는 해당 없음으로 저장하고 점수로 세지 않습니다.");
        if (outOfRange[0] > 0) notes.add("1~5 범위 밖이거나 숫자가 아닌 점수 " + outOfRange[0] + "개가 있습니다. 원본을 확인해 주세요.");
        return new Extraction(MAPPING_VERSION, values, notes);
    }

    /** 원본 1행의 사람이 읽는 머리글 */
    private static String header(Sheet sheet, Map<String, Integer> codes, String code) {
        String text = sheet.text(1, codes.get(WorkbookCells.normal(code)));
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static void addExportDate(Sheet sheet, List<ExtractedValue> values) {
        Integer labelCol = sheet.row(1).entrySet().stream().filter(e -> e.getValue().text() != null && e.getValue().text().trim().toLowerCase(Locale.ROOT).startsWith("export date"))
                .map(Map.Entry::getKey).findFirst().orElse(null);
        if (labelCol == null) return;
        Integer valueCol = sheet.row(1).keySet().stream().filter(c -> c > labelCol).findFirst().orElse(null);
        if (valueCol != null) values.add(meta("export_date", "파일에 적힌 내보낸 날짜", sheet.cell(1, valueCol), WorkbookCells.ref(1, valueCol)));
    }

    private static ExtractedValue meta(String key, String label, Cell cell, String ref) {
        if (cell == null || cell.text() == null || cell.text().isBlank()) return new ExtractedValue(META, key, label, ExtractedValue.EMPTY, null, null, null, RESULTS, ref);
        return new ExtractedValue(META, key, label, ExtractedValue.VALUE, cell.text(), null, null, RESULTS, ref);
    }

    private static ExtractedValue score(String section, String code, String label, Sheet sheet, int row, Map<String, Integer> codes, int[] outOfRange) {
        int col = codes.get(WorkbookCells.normal(code));
        Cell cell = sheet.cell(row, col);
        String ref = WorkbookCells.ref(row, col);
        if (cell == null || cell.text() == null || cell.text().isBlank()) return new ExtractedValue(section, code, label, ExtractedValue.EMPTY, null, null, null, RESULTS, ref);
        String lower = cell.text().trim().toLowerCase(Locale.ROOT);
        if (lower.equals("no impact/dependency") || lower.equals("not applicable") || lower.equals("na") || lower.equals("n/a")) {
            return new ExtractedValue(section, code, label, ExtractedValue.NOT_APPLICABLE, cell.text(), null, null, RESULTS, ref);
        }
        BigDecimal num = cell.num();
        if (num == null || num.compareTo(BigDecimal.ONE) < 0 || num.compareTo(BigDecimal.valueOf(5)) > 0) outOfRange[0]++;
        return new ExtractedValue(section, code, label, ExtractedValue.VALUE, cell.text(), num, null, RESULTS, ref);
    }
}
