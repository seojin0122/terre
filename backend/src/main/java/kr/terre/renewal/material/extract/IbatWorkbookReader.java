package kr.terre.renewal.material.extract;

import kr.terre.renewal.material.extract.WorkbookCells.Cell;
import kr.terre.renewal.material.extract.WorkbookCells.Sheet;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * IBAT report_data.xlsx 읽기. 회사 회신의 추출 대상만 읽는다: 민감지역 여부, 보호지역 · KBA 최소 거리, 개수와 목록, 멸종위기종 수, 적용 버퍼.
 * 상세 정의서 전의 잠정 기준이다. 원본 표기를 그대로 두고 뜻을 바꾸지 않는다:
 * - 민감지역 열은 예/아니오로 바꾸지 않고 원문을 보여 준다.
 * - 멸종위기종은 CR · EN · VU 를 합치지 않는다(합계와 중복 처리는 정의서로 정한다).
 * - 버퍼는 원본 값을 보존하고 Terre 반경으로 바꾸지 않는다.
 * 값은 로그와 오류 문구에 넣지 않는다.
 */
@Component("renewalIbatWorkbookReader")
public class IbatWorkbookReader {

    public static final String MAPPING_VERSION = "ibat-provisional-20261105";
    static final String OVERALL = "Overall Results", PROTECTED = "WDPA Data", KBA = "KBA Data";

    public static final String SUMMARY = "IBAT_SUMMARY", PROTECTED_AREA = "IBAT_PROTECTED_AREA", KBA_AREA = "IBAT_KBA";

    private record Field(String key, String label, String header, String unit) {
    }

    private static final List<Field> FIELDS = List.of(
            new Field("site_name", "IBAT 사이트 이름", "Site Name", null),
            new Field("site_type", "사이트 유형", "Site Type", null),
            new Field("operation_type", "운영 유형", "Operation Type", null),
            new Field("buffer", "적용 버퍼", "Buffer Distance (km)", "km"),
            new Field("sensitive", "민감지역 여부(TNFD · GRI)", "Ecologically Sensitive Locations: TNFD and GRI", null),
            new Field("pa_min_distance", "보호지역 최소 거리", "Minimum Distance to PA (km)", "km"),
            new Field("pa_count", "보호지역 개수", "No. of PAs in the Area of Influence (site and buffer)", "개"),
            new Field("kba_min_distance", "KBA 최소 거리", "Minimum Distance to KBA (km)", "km"),
            new Field("kba_count", "KBA 개수", "No. of KBAs in the Area of Influence (site and buffer)", "개"),
            new Field("species_cr", "멸종위기종 CR(출현 가능 종)", "No. CR Species", "종"),
            new Field("species_en", "멸종위기종 EN(출현 가능 종)", "No. EN Species", "종"),
            new Field("species_vu", "멸종위기종 VU(출현 가능 종)", "No. VU Species", "종"));

    public Extraction read(Path file) throws ExtractionFailed {
        Map<String, Sheet> sheets = WorkbookCells.scan(file, Set.of(OVERALL, PROTECTED, KBA));
        Sheet overall = sheets.get(OVERALL);
        if (overall == null) throw new ExtractionFailed("IBAT 결과 시트(" + OVERALL + ")를 찾지 못했습니다. report_data.xlsx 인지 확인해 주세요");
        Map<String, Integer> headers = WorkbookCells.headers(overall, 1);
        List<String> missing = FIELDS.stream().map(Field::header).filter(h -> !headers.containsKey(WorkbookCells.normal(h))).toList();
        if (!missing.isEmpty()) throw new ExtractionFailed(OVERALL + " 시트에서 찾지 못한 머리글: " + String.join(", ", missing));

        int siteCol = headers.get(WorkbookCells.normal("Site Name"));
        List<Integer> siteRows = overall.rowsWithValue(siteCol, 2);
        if (siteRows.isEmpty()) throw new ExtractionFailed(OVERALL + " 시트에 사이트 행이 없습니다");
        if (siteRows.size() > 1) {
            // 어느 사이트가 이 사업장인지 파일만으로 정할 수 없다
            throw new ExtractionFailed("사이트가 " + siteRows.size() + "개인 파일입니다. 사업장 하나의 내보내기 파일을 올려 주세요");
        }
        int row = siteRows.get(0);
        List<ExtractedValue> values = new ArrayList<>();
        for (Field f : FIELDS) {
            int col = headers.get(WorkbookCells.normal(f.header()));
            values.add(value(SUMMARY, f.key(), f.label(), overall.cell(row, col), f.unit(), OVERALL, WorkbookCells.ref(row, col)));
        }
        List<String> notes = new ArrayList<>();
        notes.add("민감지역 여부는 " + "Ecologically Sensitive Locations: TNFD and GRI" + " 열의 원문입니다. 값의 뜻은 정의서로 확인해야 합니다.");
        notes.add("멸종위기종은 CR · EN · VU 를 따로 두었습니다. 합계와 중복 처리는 정의서로 정합니다.");
        notes.add("Unknown 은 미평가, Not Applicable 은 해당 없음으로 표시했습니다. 정의서로 확인이 필요합니다.");
        notes.add("CSRD 열, STAR 점수, 면적 열, 종 목록 시트(적용 버퍼 · 50 km)는 읽지 않았습니다. 사이트 면적은 IBAT 값으로 채우지 않습니다.");

        listRows(sheets.get(PROTECTED), PROTECTED, "Protected Area Name", PROTECTED_AREA, "pa", values, notes);
        listRows(sheets.get(KBA), KBA, "KBA Name", KBA_AREA, "kba", values, notes);
        return new Extraction(MAPPING_VERSION, values, notes);
    }

    /** 목록 한 행 = 이름과 사업장까지 거리 */
    private static void listRows(Sheet sheet, String sheetName, String nameHeader, String section, String prefix, List<ExtractedValue> out, List<String> notes) {
        if (sheet == null) {
            notes.add(sheetName + " 시트가 없어 목록을 읽지 못했습니다.");
            return;
        }
        Map<String, Integer> headers = WorkbookCells.headers(sheet, 1);
        Integer name = headers.get(WorkbookCells.normal(nameHeader));
        Integer distance = headers.get(WorkbookCells.normal("Distance from Site (km)"));
        if (name == null || distance == null) {
            notes.add(sheetName + " 시트의 머리글이 달라 목록을 읽지 못했습니다.");
            return;
        }
        for (int row : sheet.rowsWithValue(name, 2)) {
            out.add(value(section, prefix + ":" + row, sheet.text(row, name), sheet.cell(row, distance), "km", sheetName, WorkbookCells.ref(row, distance)));
        }
    }

    private static ExtractedValue value(String section, String key, String label, Cell cell, String unit, String sheet, String ref) {
        if (cell == null || cell.text() == null || cell.text().isBlank()) return new ExtractedValue(section, key, label, ExtractedValue.EMPTY, null, null, unit, sheet, ref);
        String text = cell.text();
        String lower = text.trim().toLowerCase(java.util.Locale.ROOT);
        String state = switch (lower) {
            case "not applicable" -> ExtractedValue.NOT_APPLICABLE;
            case "unknown" -> ExtractedValue.NOT_ASSESSED;
            default -> ExtractedValue.VALUE;
        };
        return new ExtractedValue(section, key, label, state, text, ExtractedValue.VALUE.equals(state) ? cell.num() : null, unit, sheet, ref);
    }
}
