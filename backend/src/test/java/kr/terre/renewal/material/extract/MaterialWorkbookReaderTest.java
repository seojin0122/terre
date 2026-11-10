package kr.terre.renewal.material.extract;

import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 합성 파일로 추출 규칙을 확인한다. 실제 회사 파일 추출 성공을 뜻하지 않는다 */
class MaterialWorkbookReaderTest {

    private static final String[] OVERALL_HEADERS = {"Site Name", "Country", "Buffer Distance (km)", "Site Type", "Operation Type", "Area of Site (km²)",
            "Ecologically Sensitive Locations: TNFD and GRI", "Biodiversity Sensitive Areas: CSRD", "Risk Prone Areas: CSRD", "Overall Biodiversity Significance Score",
            "Biodiversity Significance: PAs", "Minimum Distance to PA (km)", "No. of PAs in the Area of Influence (site and buffer)", "Biodiversity Significance: KBAs",
            "Minimum Distance to KBA (km)", "No. of KBAs in the Area of Influence (site and buffer)", "x1", "x2", "x3", "x4", "x5", "No. CR Species", "No. EN Species", "No. VU Species", "x6", "x7", "Notes"};

    @TempDir
    Path dir;

    private final IbatWorkbookReader ibat = new IbatWorkbookReader();
    private final BrfWorkbookReader brf = new BrfWorkbookReader();

    private Path ibatFile(int sites) throws Exception {
        Path file = dir.resolve("ibat-" + sites + ".xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            XSSFSheet overall = wb.createSheet("Overall Results");
            Row h = overall.createRow(0);
            for (int i = 0; i < OVERALL_HEADERS.length; i++) h.createCell(i).setCellValue(OVERALL_HEADERS[i]);
            for (int s = 0; s < sites; s++) {
                Row r = overall.createRow(1 + s);
                r.createCell(0).setCellValue("합성 사이트 " + s);
                r.createCell(2).setCellValue(20);
                r.createCell(3).setCellValue("합성 유형");
                r.createCell(4).setCellValue("Not Applicable");
                r.createCell(6).setCellValue("합성 판정");
                r.createCell(11).setCellValue(3.25);
                r.createCell(12).setCellValue(2);
                // 14(KBA 최소 거리)는 비운다: 빈칸은 0 이 아니다
                r.createCell(15).setCellValue("Unknown");
                r.createCell(21).setCellValue(1);
                r.createCell(22).setCellValue(0);
                r.createCell(23).setCellValue(4);
            }
            XSSFSheet pa = wb.createSheet("WDPA Data");
            Row ph = pa.createRow(0);
            ph.createCell(5).setCellValue("Protected Area Name");
            ph.createCell(17).setCellValue("Distance from Site (km)");
            for (int i = 0; i < 2; i++) {
                Row r = pa.createRow(1 + i);
                r.createCell(5).setCellValue("합성 보호지역 " + i);
                r.createCell(17).setCellValue(i + 0.5);
            }
            XSSFSheet kba = wb.createSheet("KBA Data");
            Row kh = kba.createRow(0);
            kh.createCell(5).setCellValue("KBA Name");
            kh.createCell(10).setCellValue("Distance from Site (km)");
            kba.createRow(1).createCell(5).setCellValue("합성 KBA");
            wb.createSheet("Species Data").createRow(0).createCell(4).setCellValue("Scientific Name");
            wb.write(out);
        }
        return file;
    }

    private static ExtractedValue get(List<ExtractedValue> values, String key) {
        return values.stream().filter(v -> v.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void ibatKeepsSourceValuesAndCellPositions() throws Exception {
        Path file = ibatFile(1);
        Extraction e = ibat.read(file);
        assertThat(e.mappingVersion()).contains("provisional");
        ExtractedValue distance = get(e.values(), "pa_min_distance");
        assertThat(distance.state()).isEqualTo(ExtractedValue.VALUE);
        assertThat(distance.text()).isEqualTo("3.25");
        assertThat(distance.sheet()).isEqualTo("Overall Results");
        assertThat(distance.cell()).isEqualTo("L2");
        assertThat(WorkbookCells.read(file, distance.sheet(), distance.cell())).isEqualTo("3.25");
        // 버퍼는 원본 값 그대로
        assertThat(get(e.values(), "buffer").text()).isEqualTo("20");
        assertThat(get(e.values(), "buffer").unit()).isEqualTo("km");
        // 민감지역 판정은 원문 그대로이고 예/아니오로 바꾸지 않는다
        assertThat(get(e.values(), "sensitive").text()).isEqualTo("합성 판정");
    }

    @Test
    void ibatSeparatesEmptyNotApplicableUnknownAndZero() throws Exception {
        Extraction e = ibat.read(ibatFile(1));
        assertThat(get(e.values(), "kba_min_distance").state()).isEqualTo(ExtractedValue.EMPTY);
        assertThat(get(e.values(), "kba_min_distance").num()).isNull();
        assertThat(get(e.values(), "operation_type").state()).isEqualTo(ExtractedValue.NOT_APPLICABLE);
        assertThat(get(e.values(), "kba_count").state()).isEqualTo(ExtractedValue.NOT_ASSESSED);
        // 진짜 0 은 값이다
        assertThat(get(e.values(), "species_en").state()).isEqualTo(ExtractedValue.VALUE);
        assertThat(get(e.values(), "species_en").num()).isEqualByComparingTo("0");
    }

    @Test
    void ibatDoesNotSumThreatenedSpeciesOrReadSpeciesLists() throws Exception {
        Extraction e = ibat.read(ibatFile(1));
        assertThat(e.values()).extracting(ExtractedValue::key).contains("species_cr", "species_en", "species_vu")
                .noneMatch(k -> k.contains("total") || k.equals("species_count"));
        assertThat(e.values()).noneMatch(v -> v.sheet().startsWith("Species"));
    }

    @Test
    void ibatReadsProtectedAreaAndKbaLists() throws Exception {
        Extraction e = ibat.read(ibatFile(1));
        List<ExtractedValue> pa = e.values().stream().filter(v -> v.section().equals(IbatWorkbookReader.PROTECTED_AREA)).toList();
        assertThat(pa).hasSize(2);
        assertThat(pa.get(0).label()).isEqualTo("합성 보호지역 0");
        assertThat(pa.get(0).text()).isEqualTo("0.5");
        assertThat(pa.get(0).cell()).isEqualTo("R2");
        List<ExtractedValue> kba = e.values().stream().filter(v -> v.section().equals(IbatWorkbookReader.KBA_AREA)).toList();
        assertThat(kba).hasSize(1);
        assertThat(kba.get(0).state()).isEqualTo(ExtractedValue.EMPTY);
    }

    @Test
    void ibatRefusesFilesWithSeveralSites() throws Exception {
        Path file = ibatFile(2);
        assertThatThrownBy(() -> ibat.read(file)).isInstanceOf(ExtractionFailed.class).hasMessageContaining("사이트가 2개");
    }

    @Test
    void ibatRefusesOtherWorkbooksWithoutShowingValues() throws Exception {
        Path other = dir.resolve("other.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(other)) {
            wb.createSheet("Sheet1").createRow(0).createCell(0).setCellValue("다른 파일의 비밀 값");
            wb.write(out);
        }
        assertThatThrownBy(() -> ibat.read(other)).isInstanceOf(ExtractionFailed.class).hasMessageContaining("Overall Results").hasMessageNotContaining("비밀");
        assertThatThrownBy(() -> brf.read(other)).isInstanceOf(ExtractionFailed.class).hasMessageContaining("Scape Risk Results").hasMessageNotContaining("비밀");
    }

    @Test
    void brokenFileIsAnExtractionFailureNotACrash() throws Exception {
        Path broken = dir.resolve("broken.xlsx");
        Files.write(broken, "PK이것은 Excel 이 아닙니다".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> ibat.read(broken)).isInstanceOf(ExtractionFailed.class);
    }

    private Path brfFile(int sites, boolean stray) throws Exception {
        Path file = dir.resolve("brf-" + sites + "-" + stray + ".xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            XSSFSheet sheet = wb.createSheet("Scape Risk Results");
            Row human = sheet.createRow(0);
            human.createCell(0).setCellValue("제목");
            Row codes = sheet.createRow(1);
            codes.createCell(0).setCellValue("Site ID");
            codes.createCell(2).setCellValue("Site Name");
            CreationHelper helper = wb.getCreationHelper();
            XSSFCellStyle dateStyle = wb.createCellStyle();
            dateStyle.setDataFormat(helper.createDataFormat().getFormat("yyyy-mm-dd"));
            human.createCell(4).setCellValue("Export Date:");
            var dateCell = human.createCell(5);
            dateCell.setCellValue(LocalDate.of(2026, 3, 9));
            dateCell.setCellStyle(dateStyle);
            String[] names = {"SPH", "SRG", "SRP", "SRC1", "SRC2", "SRC3", "SRC4", "SRC5", "SRC6", "SRC7", "SRC8", "SRC9", "SRC10", "SRC11", "SRC12", "SRC13", "SRC14", "SRC15"};
            for (int i = 0; i < names.length; i++) codes.createCell(16 + i).setCellValue(names[i]);
            // 소수를 한 자리로 보이게 해도 저장된 값을 읽어야 한다
            XSSFCellStyle oneDecimal = wb.createCellStyle();
            oneDecimal.setDataFormat(helper.createDataFormat().getFormat("0.0"));
            for (int s = 0; s < sites; s++) {
                Row r = sheet.createRow(2 + s);
                r.createCell(0).setCellValue("S" + s);
                r.createCell(2).setCellValue("합성 사이트");
                var first = r.createCell(16);
                first.setCellValue(3.25);
                first.setCellStyle(oneDecimal);
                r.createCell(17).setCellValue("No impact/dependency");
                for (int i = 2; i < names.length; i++) if (i != 5) r.createCell(16 + i).setCellValue(2);
                // 5번째 칸(SRC3)은 비운다
            }
            if (stray) sheet.createRow(185).createCell(30).setCellValue(77);
            wb.write(out);
        }
        return file;
    }

    @Test
    void brfReadsThreeRiskTypesAndFifteenCategories() throws Exception {
        Extraction e = brf.read(brfFile(1, true));
        assertThat(e.values().stream().filter(v -> v.section().equals(BrfWorkbookReader.RISK_TYPE))).hasSize(3);
        assertThat(e.values().stream().filter(v -> v.section().equals(BrfWorkbookReader.CATEGORY))).hasSize(15);
        assertThat(get(e.values(), "SPH").cell()).isEqualTo("Q3");
        assertThat(get(e.values(), "SPH").label()).contains("물리적 위험");
    }

    @Test
    void brfLabelsComeFromTheSourceHeaderWhenPresent() throws Exception {
        Path file = dir.resolve("labels.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            XSSFSheet sheet = wb.createSheet("Scape Risk Results");
            Row human = sheet.createRow(0), codes = sheet.createRow(1);
            codes.createCell(0).setCellValue("Site ID");
            String[] names = {"SPH", "SRG", "SRP", "SRC1", "SRC2", "SRC3", "SRC4", "SRC5", "SRC6", "SRC7", "SRC8", "SRC9", "SRC10", "SRC11", "SRC12", "SRC13", "SRC14", "SRC15"};
            for (int i = 0; i < names.length; i++) codes.createCell(1 + i).setCellValue(names[i]);
            human.createCell(1).setCellValue("원본 물리 머리글");
            human.createCell(4).setCellValue("원본 범주 머리글");
            sheet.createRow(2).createCell(0).setCellValue("S");
            wb.write(out);
        }
        Extraction e = brf.read(file);
        assertThat(get(e.values(), "SPH").label()).isEqualTo("물리적 위험 · 원본 물리 머리글");
        assertThat(get(e.values(), "SRC1").label()).isEqualTo("원본 범주 머리글");
        assertThat(get(e.values(), "SRC2").label()).isEqualTo("Regulating & Supporting Services - Enabling");
    }

    @Test
    void brfNoImpactIsNotZeroAndBlankIsNotAScore() throws Exception {
        Extraction e = brf.read(brfFile(1, false));
        ExtractedValue noImpact = get(e.values(), "SRG");
        assertThat(noImpact.state()).isEqualTo(ExtractedValue.NOT_APPLICABLE);
        assertThat(noImpact.num()).isNull();
        assertThat(noImpact.text()).isEqualTo("No impact/dependency");
        ExtractedValue blank = get(e.values(), "SRC3");
        assertThat(blank.state()).isEqualTo(ExtractedValue.EMPTY);
        assertThat(blank.num()).isNull();
    }

    @Test
    void brfReadsStoredNumberNotTheRoundedDisplay() throws Exception {
        Extraction e = brf.read(brfFile(1, false));
        assertThat(get(e.values(), "SPH").num()).isEqualByComparingTo("3.25");
        assertThat(get(e.values(), "SPH").text()).isEqualTo("3.25");
    }

    @Test
    void brfIgnoresStrayCellsAndReadsExportDate() throws Exception {
        Extraction e = brf.read(brfFile(1, true));
        assertThat(e.values()).noneMatch(v -> "77".equals(v.text()));
        assertThat(get(e.values(), "export_date").text()).isEqualTo("2026-03-09");
        assertThat(get(e.values(), "export_date").cell()).isEqualTo("F1");
    }

    @Test
    void brfRefusesSeveralSites() throws Exception {
        Path file = brfFile(2, false);
        assertThatThrownBy(() -> brf.read(file)).isInstanceOf(ExtractionFailed.class).hasMessageContaining("사이트가 2개");
    }

    @Test
    void brfFlagsScoresOutsideTheScale() throws Exception {
        Path file = dir.resolve("range.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            XSSFSheet sheet = wb.createSheet("Scape Risk Results");
            sheet.createRow(0);
            Row codes = sheet.createRow(1);
            codes.createCell(0).setCellValue("Site ID");
            String[] names = {"SPH", "SRG", "SRP", "SRC1", "SRC2", "SRC3", "SRC4", "SRC5", "SRC6", "SRC7", "SRC8", "SRC9", "SRC10", "SRC11", "SRC12", "SRC13", "SRC14", "SRC15"};
            for (int i = 0; i < names.length; i++) codes.createCell(1 + i).setCellValue(names[i]);
            Row r = sheet.createRow(2);
            r.createCell(0).setCellValue("S");
            r.createCell(1).setCellValue(9);
            wb.write(out);
        }
        assertThat(brf.read(file).notes()).anyMatch(n -> n.contains("범위 밖"));
    }

    @Test
    void streamingReadSkipsThousandsOfEmptyStyledCells() throws Exception {
        Path file = dir.resolve("styled.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            XSSFSheet sheet = wb.createSheet("S");
            XSSFCellStyle style = wb.createCellStyle();
            style.setWrapText(true);
            for (int r = 0; r < 2000; r++) {
                Row row = sheet.createRow(r);
                for (int c = 0; c < 20; c++) row.createCell(c).setCellStyle(style);
            }
            sheet.getRow(5).getCell(3).setCellValue("값");
            wb.write(out);
        }
        WorkbookCells.Sheet sheet = WorkbookCells.scan(file, java.util.Set.of("S")).get("S");
        assertThat(sheet.text(6, 4)).isEqualTo("값");
        assertThat(sheet.rowsWithValue(4, 1)).containsExactly(6);
    }
}
