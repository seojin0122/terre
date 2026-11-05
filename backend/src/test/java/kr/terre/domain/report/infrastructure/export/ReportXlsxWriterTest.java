package kr.terre.domain.report.infrastructure.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import kr.terre.domain.report.model.ReportFormat;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** Excel을 실제로 다시 열어 저장된 근거·숫자·후보와 입력 문자열의 안전한 셀 형식을 확인한다. */
class ReportXlsxWriterTest {
    private final ReportXlsxWriter writer = new ReportXlsxWriter();

    @Test
    void LEAP의_공시코드가_없으면_null_문자열을_출력하지_않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("leap", row("basis", "저장 당시 TNFD", "stages", List.of(
                row("name", "Locate", "disclosures", java.util.Arrays.asList(null, "STR-D"),
                        "fulfilled", 0, "total", 2, "value", null))));
        try (XSSFWorkbook workbook = open(snapshot)) {
            assertThat(text(workbook)).contains("데이터 없음, STR-D").doesNotContain("null, STR-D");
        }
    }

    @Test
    void 고지는_저장된_문구만_출력하고_현재_문구로_채우지_않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("conflictNotice", Map.of("title", "당시 고지 제목", "body", List.of("당시 고지 첫 문단", "당시 고지 둘째 문단")));
        try (XSSFWorkbook workbook = open(snapshot)) {
            assertThat(text(workbook)).contains("당시 고지 제목", "당시 고지 첫 문단", "당시 고지 둘째 문단")
                    .doesNotContain("프로젝트도 판매합니다");
        }
        snapshot.remove("conflictNotice");
        try (XSSFWorkbook workbook = open(snapshot)) {
            assertThat(text(workbook)).doesNotContain("당시 고지 제목", "프로젝트도 판매합니다");
        }
    }

    @Test
    void Excel만_지원하고_기업전체_스냅샷과_LEAP을_출력한다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("sites", List.of(site("광주 북구 사업장", 0), site("광주 광산구 사업장", 12.4)));
        String before = snapshot.toString();
        assertThat(writer.supports(ReportFormat.XLSX)).isTrue();
        assertThat(writer.supports(ReportFormat.PDF)).isFalse();
        assertThat(writer.supports(null)).isFalse();

        try (XSSFWorkbook workbook = open(snapshot)) {
            assertThat(IntStream.range(0, workbook.getNumberOfSheets()).mapToObj(workbook::getSheetName))
                    .containsExactly("요약", "근거항목별 근거", "사업장 진단", "출처");
            String text = text(workbook);
            assertThat(text).contains("광주 북구 사업장", "광주 광산구 사업장", "기업 전체 · 등록 사업장 2곳",
                    "Locate 위치 파악", "Evaluate 의존·영향", "Assess 위험·기회", "Prepare 대응·공시",
                    "업종-압력 대조표: 기본 v1", "공개된 출처");
            assertThat(text).contains("0 ha(0 km²)", "12.40 ha(0.124 km²)");
        }
        assertThat(snapshot.toString()).isEqualTo(before);
    }

    @Test
    void 전체와_충족_숫자로_수식을_만들고_설명완료를_분자에_넣지_않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("coverage", coverage(10, 4, 2));
        try (XSSFWorkbook workbook = open(snapshot)) {
            Sheet summary = workbook.getSheet("요약");
            assertThat(summary.getRow(3).getCell(1).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(summary.getRow(3).getCell(1).getNumericCellValue()).isEqualTo(10);
            assertThat(summary.getRow(4).getCell(1).getNumericCellValue()).isEqualTo(4);
            assertThat(summary.getRow(5).getCell(1).getNumericCellValue()).isEqualTo(2);
            Cell rate = summary.getRow(9).getCell(1);
            assertThat(rate.getCellFormula()).isEqualTo("IFERROR(B5/B4,0)");
            assertThat(rate.getCachedFormulaResultType()).isEqualTo(CellType.NUMERIC);
            assertThat(rate.getNumericCellValue()).isEqualTo(0.4);
            assertThat(workbook.getCreationHelper().createFormulaEvaluator().evaluate(rate).getNumberValue()).isEqualTo(0.4);
        }
    }

    @Test
    void 숫자0과_없는값을_구분하고_대상항목이_없으면_대응률을_계산하지_않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("coverage", coverage(0, 0, 0));
        snapshot.put("indicators", List.of(indicator(List.of(row("valueNum", BigDecimal.ZERO, "unit", "m³",
                "verification", "PREDICTED", "updatedAt", null)), null)));
        try (XSSFWorkbook workbook = open(snapshot)) {
            Sheet summary = workbook.getSheet("요약");
            assertThat(summary.getRow(3).getCell(1).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(summary.getRow(3).getCell(1).getNumericCellValue()).isZero();
            assertThat(summary.getRow(9).getCell(1).getCellType()).isEqualTo(CellType.STRING);
            assertThat(summary.getRow(9).getCell(1).getStringCellValue()).isEqualTo("데이터 없음");
            assertThat(text(workbook)).contains("0 m³");
            Cell fileName = workbook.getSheet("근거항목별 근거").getRow(1).getCell(8);
            assertThat(fileName.getStringCellValue()).isEmpty();
        }
        snapshot.put("coverage", coverage(10, 0, 0));
        try (XSSFWorkbook workbook = open(snapshot)) {
            Cell rate = workbook.getSheet("요약").getRow(9).getCell(1);
            assertThat(rate.getCellType()).isEqualTo(CellType.FORMULA);
            assertThat(rate.getNumericCellValue()).isZero();
        }
        snapshot.put("coverage", Map.of());
        try (XSSFWorkbook workbook = open(snapshot)) {
            Sheet summary = workbook.getSheet("요약");
            assertThat(summary.getRow(3).getCell(1).getStringCellValue()).isEqualTo("데이터 없음");
            assertThat(summary.getRow(9).getCell(1).getCellType()).isEqualTo(CellType.STRING);
            assertThat(summary.getRow(9).getCell(1).getStringCellValue()).isEqualTo("데이터 없음");
        }
    }

    @Test
    void 부분충족_항목은_사업장별_근거와_사유와_미충족을_빈행중복없이_출력한다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        Map<String, Object> item = indicator(List.of(
                row("siteId", 1, "valueNum", new BigDecimal("1200.500"), "unit", "m³", "sourceLabel", "첫 사업장 원장",
                        "verification", "VERIFIED", "updatedAt", "2026-11-04T12:34:56.123456+09:00"),
                row("siteId", 2L, "siteName", "같은 이름", "valueNum", BigDecimal.ZERO, "unit", "m³", "sourceLabel", "둘째 사업장 원장",
                        "updatedAt", "2026-11-04T03:34:56.1Z")), null);
        item.put("hint", "사용량을 입력해 주세요");
        item.put("sites", List.of(
                row("siteId", 1L, "siteName", "같은 이름", "status", "FULFILLED", "explanation", null),
                row("siteId", 2, "siteName", "같은 이름", "status", "FULFILLED", "explanation", null),
                row("siteId", 3L, "siteName", "설명한 사업장", "status", "EXPLAINED", "explanation",
                        row("kind", "NOT_MEASURABLE", "reason", "계량기 없음", "plan", "2027년 설치")),
                row("siteId", 4L, "siteName", "미입력 사업장", "status", "OPEN", "explanation", null)));
        snapshot.put("indicators", List.of(item));

        try (XSSFWorkbook workbook = open(snapshot)) {
            Sheet sheet = workbook.getSheet("근거항목별 근거");
            assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(5); // 머리행 + 사유 + 미충족 + 근거 두 건
            List<Row> rows = IntStream.rangeClosed(1, sheet.getLastRowNum()).mapToObj(sheet::getRow).toList();
            List<Row> fulfilled = rows.stream().filter(r -> "기업입력 · 충족".equals(r.getCell(4).getStringCellValue())).toList();
            assertThat(fulfilled).hasSize(2);
            assertThat(fulfilled.get(0).getCell(5).getStringCellValue()).isEqualTo("1200.500 m³");
            assertThat(fulfilled.get(0).getCell(6).getStringCellValue()).isEqualTo("첫 사업장 원장");
            assertThat(fulfilled.get(0).getCell(9).getStringCellValue()).isEqualTo("같은 이름");
            assertThat(fulfilled.get(0).getCell(10).getStringCellValue()).isEqualTo("2026-11-04T12:34:56+09:00");
            assertThat(fulfilled.get(1).getCell(5).getStringCellValue()).isEqualTo("0 m³");
            assertThat(fulfilled.get(1).getCell(6).getStringCellValue()).isEqualTo("둘째 사업장 원장");
            assertThat(fulfilled.get(1).getCell(10).getStringCellValue()).isEqualTo("2026-11-04T03:34:56Z");
            assertThat(rows.stream().filter(r -> "설명한 사업장".equals(r.getCell(9).getStringCellValue())))
                    .singleElement().satisfies(r -> {
                        assertThat(r.getCell(4).getStringCellValue()).isEqualTo("기업입력 · 설명 완료");
                        assertThat(r.getCell(5).getStringCellValue()).contains("계량기 없음", "2027년 설치");
                    });
            assertThat(rows.stream().filter(r -> "미입력 사업장".equals(r.getCell(9).getStringCellValue())))
                    .singleElement().satisfies(r -> {
                        assertThat(r.getCell(4).getStringCellValue()).isEqualTo("기업입력 · 미충족");
                        assertThat(r.getCell(5).getStringCellValue()).isEqualTo("사용량을 입력해 주세요");
                    });
        }
    }

    @Test
    void 사업장에_근거가_여러건이면_모든근거를_각각보존하고_공통근거와_혼동하지_않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        Map<String, Object> item = indicator(List.of(
                row("siteId", 1L, "siteName", "사업장 A", "valueText", "첫 근거"),
                row("siteId", 1L, "siteName", "사업장 A", "valueText", "두 번째 근거"),
                row("valueText", "기업 공통 근거")), null);
        item.put("sites", List.of(row("siteId", 1L, "siteName", "사업장 A", "status", "FULFILLED")));
        snapshot.put("indicators", List.of(item));
        try (XSSFWorkbook workbook = open(snapshot)) {
            Sheet sheet = workbook.getSheet("근거항목별 근거");
            assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(4);
            assertThat(sheet.getRow(1).getCell(4).getStringCellValue()).isEqualTo("기업입력 · 충족");
            assertThat(sheet.getRow(2).getCell(4).getStringCellValue()).isEqualTo("기업입력 · 충족");
            assertThat(sheet.getRow(3).getCell(4).getStringCellValue()).isEqualTo("기업입력 · 미충족");
            assertThat(text(workbook)).contains("첫 근거", "두 번째 근거", "기업 공통 근거");
        }
    }

    @Test
    void 저장한_최근접거리는_정밀도를_유지하고_미보존_상세목록을_현재자료로_채우지_않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("sites", List.of(
                row("name", "가까운 사업장", "pressures", List.of(), "coreKm", 5, "protectedLayer", true,
                        "nearestSensitiveAreaM", new BigDecimal("12.3456789"), "protectedAreas", null, "species", null),
                row("name", "겹치는 사업장", "pressures", List.of(), "nearestSensitiveAreaM", BigDecimal.ZERO,
                        "protectedAreas", List.of(), "species", List.of())));
        try (XSSFWorkbook workbook = open(snapshot)) {
            assertThat(text(workbook)).contains("12.3456789 m", "0 m", "진단에 보호지역 상세 목록이 저장되지 않았습니다.");
            Sheet sheet = workbook.getSheet("사업장 진단");
            List<Row> missing = new ArrayList<>();
            for (Row r : sheet) {
                if (r.getCell(0) != null && "반경 5 km 보호지역".equals(r.getCell(0).getStringCellValue())) missing.add(r);
            }
            assertThat(missing).singleElement().satisfies(r ->
                    assertThat(r.getCell(1).getStringCellValue()).isEqualTo("데이터 없음"));
        }
    }

    @Test
    void 추정값의_산출방법과_가정_및_과거사유를_누락하지_않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        Map<String, Object> current = indicator(List.of(), row("kind", "ESTIMATE", "estimateValue", "연간 120 t",
                "method", "월간 사용량에 12를 곱함", "assumption", "가동률 일정", "reason", "과거 확인 사유"));
        Map<String, Object> legacy = indicator(List.of(), row("kind", "ESTIMATE", "estimateValue", "50 t",
                "reason", "옛 저장본의 산출 방법과 가정"));
        Map<String, Object> perSite = indicator(List.of(), null);
        perSite.put("sites", List.of(row("siteName", "광주 사업장", "status", "EXPLAINED", "explanation",
                row("kind", "NOT_MEASURABLE", "reason", "측정기 없음", "plan", "내년 설치"))));
        snapshot.put("indicators", List.of(current, legacy, perSite));
        try (XSSFWorkbook workbook = open(snapshot)) {
            assertThat(text(workbook)).contains("연간 120 t", "산출 방법: 월간 사용량에 12를 곱함", "가정: 가동률 일정",
                    "사유: 과거 확인 사유", "50 t", "옛 저장본의 산출 방법과 가정", "측정기 없음", "개선 계획: 내년 설치");
        }
    }

    @Test
    void Potential의_두_저장코드와_숫자단위_근거를_보존한다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("indicators", List.of(indicator(List.of(
                row("valueNum", new BigDecimal("1200.50"), "unit", "m³", "verification", "POTENTIAL"),
                row("valueText", "기존 글 근거", "valueNum", 99, "unit", "kg", "verification", "PREDICTED"),
                row("valueText", "검증된 근거", "verification", "VERIFIED")), null)));
        try (XSSFWorkbook workbook = open(snapshot)) {
            Sheet evidence = workbook.getSheet("근거항목별 근거");
            assertThat(evidence.getRow(1).getCell(5).getStringCellValue()).isEqualTo("1200.50 m³");
            assertThat(evidence.getRow(1).getCell(7).getStringCellValue()).isEqualTo("Potential");
            assertThat(evidence.getRow(2).getCell(5).getStringCellValue()).isEqualTo("기존 글 근거");
            assertThat(evidence.getRow(2).getCell(7).getStringCellValue()).isEqualTo("Potential");
            assertThat(evidence.getRow(3).getCell(7).getStringCellValue()).isEqualTo("Verified");
        }
    }

    @Test
    void 생성시점과_진단당시의_19후보_및_출처를_각각_모두_출력한다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        Map<String, Object> site = site("후보 많은 사업장", 2);
        site.put("industryMappingAtExport", mapping("생성", 101));
        site.put("industryMappingAtAssessment", mapping("진단", 99));
        snapshot.put("sites", List.of(site));
        try (XSSFWorkbook workbook = open(snapshot)) {
            String content = text(workbook);
            for (int i = 1; i <= 19; i++) {
                assertThat(content).contains("생성" + i + " · 생성 영문 업종명 " + i,
                        "진단" + i + " · 진단 영문 업종명 " + i);
            }
            assertThat(content).contains("생성 시점 국제 업종", "진단 당시 국제 업종", "사업활동 확인 필요",
                    "연계 버전 번호: 101", "연계 버전 번호: 99", "공식 연계표 기준일 2025-01-17",
                    "진단 당시 압력 출처", "국제 업종 연결을 갱신해도 압력·발전원 값은 새로 산정하지 않습니다.");
            Sheet diagnostics = workbook.getSheet("사업장 진단");
            for (Row r : diagnostics) {
                Cell value = r.getCell(1);
                if (value != null && value.getCellType() == CellType.STRING && value.getStringCellValue().startsWith("생성19 ·")) {
                    assertThat(value.getCellStyle().getWrapText()).isTrue();
                    assertThat(r.getHeightInPoints()).isGreaterThanOrEqualTo(24);
                }
            }
        }
    }

    @Test
    void 입력된_수식모양_문자열은_실행가능한_수식이나_외부링크가_되지_않는다() throws Exception {
        List<String> strings = List.of("=HYPERLINK(\"https://example.invalid\",\"클릭\")", "+SUM(1,2)", "-1+2", "@SUM(A1)");
        Map<String, Object> snapshot = snapshot();
        snapshot.put("indicators", List.of(indicator(strings.stream()
                .map(value -> row("valueText", value, "sourceLabel", value, "fileName", value)).toList(), null)));
        try (XSSFWorkbook workbook = open(snapshot)) {
            Sheet evidence = workbook.getSheet("근거항목별 근거");
            for (int i = 0; i < strings.size(); i++) {
                for (int column : List.of(5, 6, 8)) {
                    Cell cell = evidence.getRow(i + 1).getCell(column);
                    assertThat(cell.getCellType()).isEqualTo(CellType.STRING);
                    assertThat(cell.getStringCellValue()).isEqualTo(strings.get(i));
                }
            }
            assertThat(workbook.getExternalLinksTable()).isEmpty();
        }
    }

    @Test
    void 과거_단일사업장_저장본과_비어있는_선택필드도_현재값_보충없이_읽는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.remove("sites");
        snapshot.put("site", row("name", "과거 단일 사업장", "area_ha", null));
        snapshot.put("sources", null);
        snapshot.put("tableVersions", null);
        snapshot.put("indicators", List.of(row("name", "근거 없는 항목", "hint", "입력 전", "evidence", null)));
        try (XSSFWorkbook workbook = open(snapshot)) {
            assertThat(text(workbook)).contains("과거 단일 사업장", "데이터 없음", "아직 진단하지 않은 사업장입니다. 기본 정보만 포함했습니다.", "입력 전");
            assertThat(text(workbook)).doesNotContain("생성 시점 국제 업종");
        }
    }

    @Test
    void 진단에_기록되지_않은_반경과_종목록은_5km나_0종으로_보충하지_않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("sites", List.of(row("name", "예전 진단", "pressures", List.of(), "coreKm", null)));
        try (XSSFWorkbook workbook = open(snapshot)) {
            Sheet diagnostics = workbook.getSheet("사업장 진단");
            for (String label : List.of("기준 반경", "기준 반경 보호지역", "기준 반경 보호종 기록")) {
                Row found = null;
                for (Row r : diagnostics) {
                    if (r.getCell(0) != null && label.equals(r.getCell(0).getStringCellValue())) found = r;
                }
                assertThat(found).as(label).isNotNull();
                assertThat(found.getCell(1).getStringCellValue()).as(label).isEqualTo("데이터 없음");
            }
            assertThat(text(workbook)).doesNotContain("5 km", "null km");
        }
    }

    private XSSFWorkbook open(Map<String, Object> snapshot) throws Exception {
        return new XSSFWorkbook(new ByteArrayInputStream(writer.export(snapshot)));
    }

    @Test
    void 이슈의_확인우선그룹은_저장코드가_아닌_사용자용_명칭으로_출력한다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        Map<String, Object> site = site("우선 그룹 사업장", 1);
        site.put("issues", List.of(
                row("name", "합성 이슈 A", "rank", 1, "group", "FIRST", "evidence", "첫 번째 판단 근거"),
                row("name", "합성 이슈 B", "rank", 2, "group", "CHECK", "evidence", "두 번째 판단 근거"),
                row("name", "합성 이슈 C", "rank", 3, "group", "REFERENCE", "evidence", "세 번째 판단 근거")));
        snapshot.put("sites", List.of(site));

        try (XSSFWorkbook workbook = open(snapshot)) {
            List<Row> issueRows = new ArrayList<>();
            for (Row row : workbook.getSheet("사업장 진단")) {
                Cell name = row.getCell(0);
                if (name != null && name.getCellType() == CellType.STRING
                        && name.getStringCellValue().startsWith("합성 이슈 ")) issueRows.add(row);
            }
            assertThat(issueRows).hasSize(3);
            assertThat(issueRows).extracting(r -> r.getCell(2).getStringCellValue())
                    .containsExactly("우선 확인", "확인", "참고");
            assertThat(issueRows).extracting(r -> r.getCell(1).getNumericCellValue())
                    .containsExactly(1d, 2d, 3d);
            assertThat(issueRows).extracting(r -> r.getCell(3).getStringCellValue())
                    .containsExactly("첫 번째 판단 근거", "두 번째 판단 근거", "세 번째 판단 근거");
            assertThat(text(workbook)).doesNotContain("FIRST", "CHECK", "REFERENCE");
            assertThat(ReportLabels.of(ReportLabels.ISSUE_GROUP, "INCALCULABLE")).isEqualTo("산정 불가");
        }
    }

    private static String text(XSSFWorkbook workbook) {
        StringBuilder result = new StringBuilder();
        for (Sheet sheet : workbook) {
            for (Row row : sheet) {
                for (Cell cell : row) result.append(cell).append('\n');
            }
        }
        return result.toString();
    }

    private static Map<String, Object> snapshot() {
        List<Map<String, Object>> stages = new ArrayList<>();
        for (String name : List.of("Locate 위치 파악", "Evaluate 의존·영향", "Assess 위험·기회", "Prepare 대응·공시")) {
            stages.add(row("name", name, "disclosures", List.of("공시 1"), "fulfilled", 0, "total", 1, "value", null));
        }
        return row("generatedAt", "2026.11.03 18:00", "org", row("name", "합성 기업"),
                "framework", row("code", "TNFD", "name", "TNFD", "version", "1.0"),
                "coverage", coverage(10, 4, 2), "leap", row("basis", "TNFD 권고안 기준", "stages", stages),
                "sites", List.of(), "indicators", List.of(), "sources", List.of("공개된 출처"),
                "tableVersions", List.of(row("kind", "INDUSTRY_PRESSURE", "label", "기본 v1")));
    }

    private static Map<String, Object> coverage(int total, int fulfilled, int explained) {
        return row("total", total, "fulfilled", fulfilled, "explained", explained,
                "counts", row("SECURED", 4, "OBTAINABLE", 3, "CORP_INPUT", 3));
    }

    private static Map<String, Object> indicator(List<Map<String, Object>> evidence, Map<String, Object> explanation) {
        return row("name", "물 사용량", "code", "TNFD-1", "pillar", "지표", "disclosureCode", "M1",
                "disclosureName", "측정", "state", "CORP_INPUT", "status", "OPEN", "evidence", evidence,
                "explanation", explanation);
    }

    private static Map<String, Object> site(String name, double area) {
        return row("name", name, "area_ha", area, "pressures", List.of(row("name", "물 사용",
                        "score", 0, "level", "ND", "source", "진단 당시 압력 출처")),
                "issues", List.of(), "actions", List.of(), "species", List.of(), "protectedAreas", List.of());
    }

    private static Map<String, Object> mapping(String when, long version) {
        return row("edition", "ISIC Rev.5", "status", "REQUIRES_ACTIVITY_DETAIL", "requiresActivityDetail", true,
                "candidates", IntStream.rangeClosed(1, 19).mapToObj(i -> row("code", when + i,
                        "title", when + " 영문 업종명 " + i)).toList(),
                "provenance", row("versionId", version, "label", when + " 판본", "fileSha256", "합성 해시 " + version,
                        "sources", row("correspondence", "공식 연계표 기준일 2025-01-17")));
    }

    private static Map<String, Object> row(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) result.put((String) values[i], values[i + 1]);
        return result;
    }
}
