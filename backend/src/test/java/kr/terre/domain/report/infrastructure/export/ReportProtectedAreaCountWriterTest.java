package kr.terre.domain.report.infrastructure.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 실제 파일을 다시 열어 집계의 0·미기록과 상세 목록의 미기록을 서로 구분한다. */
class ReportProtectedAreaCountWriterTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("protectedCounts")
    void exportsStoredCountWithoutInventingDetailsAndKeepsLegacySnapshots(String name, Map<String, Object> values,
            Integer expected) throws Exception {
        var site = row("name", name, "area_ha", 1, "coreKm", new BigDecimal("5.0"),
                "pressures", List.of(), "issues", List.of(), "actions", List.of(), "species", List.of());
        site.putAll(values);
        var snapshot = row("generatedAt", "2026-11-11T13:00:00+09:00", "org", row("name", "합성 기업"),
                "framework", row("code", "TNFD", "name", "TNFD", "version", "1"),
                "coverage", row("total", 0, "fulfilled", 0, "explained", 0),
                "sites", List.of(site), "indicators", List.of(), "sources", List.of(), "tableVersions", List.of());
        String before = snapshot.toString();

        byte[] pdf = new ReportPdfWriter().export(snapshot);
        try (var reader = new PdfReader(pdf)) {
            var text = new StringBuilder();
            var extractor = new PdfTextExtractor(reader);
            for (int page = 1; page <= reader.getNumberOfPages(); page++) text.append(extractor.getTextFromPage(page));
            assertThat(text.toString().replaceAll("\\s+", "")).contains("반경5.0km보호지역" + (expected == null ? "데이터없음" : expected + "곳"));
            if (!(site.get("protectedAreas") instanceof List<?>)) {
                assertThat(text.toString()).contains("진단에 보호지역 상세 목록이 저장되지 않았습니다.");
            }
        }

        byte[] xlsx = new ReportXlsxWriter().export(snapshot);
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            Cell value = null;
            for (Row row : workbook.getSheet("사업장 진단")) {
                if (row.getCell(0) != null && "반경 5.0 km 보호지역".equals(row.getCell(0).getStringCellValue())) value = row.getCell(1);
            }
            assertThat(value).isNotNull();
            if (expected == null) {
                assertThat(value.getCellType()).isEqualTo(CellType.STRING);
                assertThat(value.getStringCellValue()).isEqualTo("데이터 없음");
            } else {
                assertThat(value.getCellType()).isEqualTo(CellType.NUMERIC);
                assertThat(value.getNumericCellValue()).isEqualTo(expected.doubleValue());
            }
        }
        assertThat(snapshot.toString()).isEqualTo(before);
        if ("집계6건_상세미기록".equals(name)) {
            Path sample = Path.of("build/reports/qa109/known-protected-count");
            Files.createDirectories(sample.getParent());
            Files.write(sample.resolveSibling("known-protected-count.pdf"), pdf);
            Files.write(sample.resolveSibling("known-protected-count.xlsx"), xlsx);
        }
    }

    private static Stream<Arguments> protectedCounts() {
        var details = List.of(row("name", "첫 보호지역"), row("name", "둘째 보호지역"));
        return Stream.of(
                Arguments.of("집계6건_상세미기록", row("protectedWithinCore", 6, "protectedLayer", true, "protectedAreas", null), 6),
                Arguments.of("실제0건_상세미기록", row("protectedWithinCore", 0, "protectedLayer", true, "protectedAreas", null), 0),
                Arguments.of("새저장본_집계미기록", row("protectedWithinCore", null, "protectedAreas", details), null),
                Arguments.of("집계와목록의단위구분", row("protectedWithinCore", 6, "protectedAreas", details), 6),
                Arguments.of("레이어없음", row("protectedWithinCore", 6, "protectedLayer", false, "protectedAreas", null), null),
                Arguments.of("과거목록2건", row("protectedAreas", details), 2),
                Arguments.of("과거빈목록", row("protectedAreas", List.of()), 0),
                Arguments.of("과거목록미기록", row("protectedAreas", null), null),
                Arguments.of("과거중첩값을재해석하지않음", row("protectedAreas", null,
                        "spatial", row("protectedWithinCore", 6)), null));
    }

    private static Map<String, Object> row(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }
}
