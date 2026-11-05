package kr.terre.domain.report.infrastructure.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.lowagie.text.PageSize;
import com.lowagie.text.pdf.PdfDictionary;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import kr.terre.domain.report.model.ReportFormat;
import org.junit.jupiter.api.Test;

/** 실제 PDF를 다시 열어 한글·후보·긴 근거·스냅샷 내용을 확인한다. 회사 원본은 사용하지 않는다. */
class ReportPdfWriterTest {
    private final ReportPdfWriter writer = new ReportPdfWriter();

    @Test
    void PDF만_지원하고_모든사업장_LEAP_고지_생성시각을_한글로_출력한다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        Map<String, Object> firstSite = site("광주 동부사업장");
        firstSite.put("industryMappingAtExport", mapping("CURRENT"));
        firstSite.put("industryMappingAtAssessment", mapping("FROZEN"));
        snapshot.put("sites", List.of(firstSite, site("광주 북부사업장")));
        snapshot.put("indicators", List.of(row("code", "LAYOUT", "name", "긴 원문 근거와 실제 숫자 0", "state", "CORP_INPUT", "status", "FULFILLED", "evidence",
                List.of(row("valueText", "긴 원문 시작: " + "현장 조사 결과와 원문 위치를 대조했습니다. ".repeat(220) + " 긴 원문 끝.", "sourceLabel", "원문 12쪽", "verification", "PREDICTED"),
                        row("valueNum", BigDecimal.ZERO, "unit", "m³", "sourceLabel", "측정 원장", "verification", "VERIFIED")))));
        snapshot.put("conflictNotice", row("title", "이해상충 고지", "body", List.of("저장 당시 고지 첫 문장", "저장 당시 고지 둘째 문장")));
        String before = snapshot.toString();
        assertThat(writer.supports(ReportFormat.PDF)).isTrue();
        assertThat(writer.supports(ReportFormat.XLSX)).isFalse();
        assertThat(writer.supports(null)).isFalse();
        byte[] content = writer.export(snapshot);
        try (PdfReader reader = new PdfReader(content)) {
            String text = compact(text(reader));
            assertThat(text).contains("가상기업자연관련공시대응보고서", "광주동부사업장", "광주북부사업장",
                    "기업전체·등록사업장2곳", "2026-11-05T09:30:00+09:00", "Locate위치파악", "Evaluate의존·영향",
                    "Assess위험·기회", "Prepare대응·공시", "이해상충고지", "저장당시고지첫문장", "저장당시고지둘째문장", "공개된출처");
            assertThat(reader.getPageSize(1).getWidth()).isEqualTo(PageSize.A4.getWidth());
            assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(4);
            assertThat(text.split("이해상충고지", -1)).hasSize(2);
            assertEmbeddedFonts(reader);
        }
        assertThat(snapshot.toString()).isEqualTo(before);
        Path sample = Path.of("build/reports/pdf/task85-multiple-sites.pdf");
        Files.createDirectories(sample.getParent());
        Files.write(sample, content);
        Files.write(sample.resolveSibling("task85-layout.pdf"), content);
    }

    @Test
    void 현재와_진단당시_19개후보_명칭과_출처를_페이지넘김에도_모두보존한다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        Map<String, Object> site = site("복수 후보 사업장");
        site.put("industryMappingAtExport", mapping("CURRENT"));
        site.put("industryMappingAtAssessment", mapping("FROZEN"));
        snapshot.put("sites", List.of(site));
        String text;
        byte[] pdf = writer.export(snapshot);
        try (PdfReader reader = new PdfReader(pdf)) {
            text = compact(text(reader));
            assertThat(reader.getNumberOfPages()).isGreaterThan(3);
        }
        assertThat(text).contains("보고서생성시점국제업종연결", "진단당시국제업종연결", "사업활동확인필요", "후보전체를유지합니다.",
                "자료SHA-256:CURRENT-hash", "자료SHA-256:FROZEN-hash", "CURRENT연계판본", "FROZEN연계판본", "기준출처CURRENT", "기준출처FROZEN");
        IntStream.rangeClosed(1, 19).forEach(index -> {
            assertThat(text).contains("CURRENT" + index + "-candidate-end", "FROZEN" + index + "-candidate-end");
        });
        assertThat(text).contains(compact(ReportTexts.PRESSURE_REFERENCE_NOTE), "기존ENCORE출처");
        Path sample = Path.of("build/reports/pdf/task85-nineteen-candidates.pdf");
        Files.createDirectories(sample.getParent());
        Files.write(sample, pdf);
    }

    @Test
    void 사업장별상태_복수근거_공통근거_추정방법_정밀숫자와0을_누락하지않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("indicators", List.of(row("disclosureCode", "C2.1", "name", "폐수 배출량", "state", "CORP_INPUT", "status", "OPEN", "hint", "사용량을 입력하세요",
                "sites", List.of(row("siteId", 1L, "siteName", "같은 이름", "status", "FULFILLED"),
                        row("siteId", 2L, "siteName", "같은 이름", "status", "FULFILLED"),
                        row("siteId", 3L, "siteName", "추정 사업장", "status", "EXPLAINED", "explanation",
                                row("kind", "ESTIMATE", "estimateValue", "12.34 m³", "method", "저장된 산출 방법", "assumption", "저장된 가정")),
                        row("siteId", 4L, "siteName", "미입력 사업장", "status", "OPEN")),
                "evidence", List.of(row("siteId", 1L, "valueNum", new BigDecimal("12345678901234.5678"), "unit", "m³", "sourceLabel", "첫 번째 근거출처",
                                "verification", "VERIFIED", "fileName", "원장.pdf", "updatedAt", "2026-11-05T09:31:00.123456+09:00"),
                        row("siteId", 1L, "valueText", "동일 사업장의 두 번째 근거", "verification", "PREDICTED"),
                        row("siteId", 2L, "valueNum", BigDecimal.ZERO, "unit", "m³", "sourceLabel", "두 번째 근거출처", "verification", "POTENTIAL"),
                        row("valueText", "기업 공통 근거", "sourceLabel", "공통 근거출처")))));
        String text = compact(pdfText(snapshot));
        assertThat(text).contains("12345678901234.5678m³", "0m³", "원장.pdf", "첫번째근거출처", "두번째근거출처", "동일사업장의두번째근거",
                "기업공통근거", "공통근거출처", "Verified", "Potential", "추정사업장", "설명완료", "저장된산출방법", "저장된가정", "미입력사업장", "미충족",
                "2026-11-05T09:31:00+09:00");
    }

    @Test
    void 실제0과_누락을_구분하고_분모가0인_대응률을0퍼센트로_표시하지않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("coverage", row("total", 0, "fulfilled", 0, "explained", 0, "pct", null));
        String empty = compact(pdfText(snapshot));
        assertThat(empty).contains("데이터없음").doesNotContain("0%");
        snapshot.put("coverage", row("total", 10, "fulfilled", 0, "explained", 2, "pct", 0, "counts", Map.of()));
        String zero = compact(pdfText(snapshot));
        assertThat(zero).contains("0%", "0/10개", "2개", "설명완료는분자에서제외하고분모에는포함합니다.");
        snapshot.put("coverage", row("total", 28, "fulfilled", 2, "explained", 2, "pct", new BigDecimal("7.142857142857142")));
        String fraction = compact(pdfText(snapshot));
        assertThat(fraction).contains("7%").doesNotContain("7.142857");
    }

    @Test
    void 구형단일사업장과_미보존고지_반경_목록을_현재값으로_채우지않는다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        Map<String, Object> site = site("과거 단일 사업장");
        site.put("coreKm", null);
        site.put("species", null);
        site.put("protectedAreas", null);
        site.put("nearestSensitiveAreaM", new BigDecimal("12.3456789"));
        snapshot.remove("sites");
        snapshot.put("site", site);
        String text = compact(pdfText(snapshot));
        assertThat(text).contains("과거단일사업장", "기준반경", "데이터없음", "12.3456789m", "진단에보호지역상세목록이저장되지않았습니다.",
                "이보고서의저장본에는이해상충고지가보존되지않았습니다.");
        assertThat(text).doesNotContain("반경5km", "보호종기록0종", "보호지역0곳");
    }

    @Test
    void 긴근거와_공백없는문자열을_잘라버리지않고_표머리를_다음페이지에_반복한다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        String longText = "LONG-BEGIN " + "현장 조사 근거를 확인합니다. ".repeat(900) + " LONG-END";
        String noSpace = "LONG-ID-" + "a1".repeat(700) + "-ID-END";
        snapshot.put("indicators", List.of(row("code", "TEST-LONG", "name", "긴 근거", "state", "CORP_INPUT", "status", "FULFILLED", "evidence",
                List.of(row("valueText", longText, "sourceLabel", "긴 원문출처"), row("valueText", noSpace), row("valueText", "<script>문자 그대로</script>")))));
        byte[] pdf = writer.export(snapshot);
        try (PdfReader reader = new PdfReader(pdf)) {
            String text = compact(text(reader));
            assertThat(text).contains("LONG-BEGIN", "LONG-END", "LONG-ID-", "-ID-END", "<script>문자그대로</script>");
            // 쪽 사이에 끼어드는 반복 표 머리·쪽 번호를 빼고 나면 긴 문장의 모든 글자가 이어져야 한다.
            StringBuilder bodyText = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                bodyText.append(compact(new PdfTextExtractor(reader).getTextFromPage(page))
                        .replace("공시항목근거항목분류/상태근거/출처", "")
                        .replace("Terre·자연관련공시대응보고서" + page, ""));
            }
            String body = bodyText.toString();
            assertThat(body.split("현장조사근거를확인합니다\\.", -1)).hasSize(901);
            // PDF 그래픽 객체의 추출 순서상 후속 안내 문단이 긴 셀의 쪽 경계에 끼어들 수 있다.
            String identifierBody = body.replace("공개된출처", "")
                    .replace("보고서생성시점활성대조표업종-압력대조표:기존압력기준", "")
                    .replace("Potential은업종·위치기반값,추정값,아직검증하지않은자기보고를뜻합니다.기업입력이나첨부만으로Verified가되지는않습니다.값이없으면숫자0과구분해‘데이터없음’으로표시합니다.", "")
                    .replace("이보고서의저장본에는이해상충고지가보존되지않았습니다.", "");
            assertThat(identifierBody.split("a1", -1)).hasSize(701);
            assertThat(reader.getNumberOfPages()).isGreaterThan(5);
            int repeated = 0;
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                String pageText = compact(new PdfTextExtractor(reader).getTextFromPage(page));
                if (pageText.contains("공시항목") && pageText.contains("근거항목") && pageText.contains("근거/출처")) repeated++;
            }
            assertThat(repeated).isGreaterThan(2);
        }
        Path sample = Path.of("build/reports/pdf/task85-long-evidence.pdf");
        Files.createDirectories(sample.getParent());
        Files.write(sample, pdf);
    }

    @Test
    void LEAP의_공시코드가_없으면_null문자대신_데이터없음으로_표시한다() throws Exception {
        Map<String, Object> snapshot = snapshot();
        snapshot.put("leap", row("basis", "저장된 기준", "stages", List.of(row("name", "Locate 위치 파악", "disclosures",
                java.util.Arrays.asList("Strategy D", null), "fulfilled", 0, "total", 1))));
        assertThat(compact(pdfText(snapshot))).contains("StrategyD,데이터없음").doesNotContain("null");
    }

    private String pdfText(Map<String, Object> snapshot) throws Exception {
        try (PdfReader reader = new PdfReader(writer.export(snapshot))) { return text(reader); }
    }

    private static String text(PdfReader reader) throws Exception {
        StringBuilder text = new StringBuilder();
        for (int page = 1; page <= reader.getNumberOfPages(); page++) text.append(new PdfTextExtractor(reader).getTextFromPage(page)).append('\n');
        return text.toString();
    }

    private static String compact(String text) { return text.replaceAll("\\s+", ""); }

    private static void assertEmbeddedFonts(PdfReader reader) {
        PdfDictionary fonts = reader.getPageN(1).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.FONT);
        assertThat(fonts.getKeys()).isNotEmpty();
        for (PdfName key : fonts.getKeys()) {
            PdfDictionary font = fonts.getAsDict(key);
            PdfDictionary descendant = font.getAsArray(PdfName.DESCENDANTFONTS).getAsDict(0);
            assertThat(descendant.getAsDict(PdfName.FONTDESCRIPTOR).get(PdfName.FONTFILE2)).isNotNull();
            assertThat(font.get(PdfName.TOUNICODE)).isNotNull();
        }
    }

    private static Map<String, Object> snapshot() {
        return row("generatedAt", "2026-11-05T09:30:00.123+09:00", "org", row("name", "가상기업"),
                "framework", row("code", "TNFD", "name", "TNFD", "version", "v1"),
                "coverage", row("total", 10, "fulfilled", 4, "explained", 2, "pct", 40,
                        "counts", row("SECURED", 4, "OBTAINABLE", 2, "CORP_INPUT", 4)),
                "leap", row("basis", "저장 당시 TNFD 판정", "stages", List.of(
                        row("name", "Locate 위치 파악", "disclosures", List.of("Strategy D"), "fulfilled", 1, "total", 2, "value", "2 ha"),
                        row("name", "Evaluate 의존·영향", "disclosures", List.of("Strategy A"), "fulfilled", 1, "total", 2),
                        row("name", "Assess 위험·기회", "disclosures", List.of(), "fulfilled", 1, "total", 3),
                        row("name", "Prepare 대응·공시", "disclosures", List.of(), "fulfilled", 1, "total", 3))),
                "sites", List.of(), "indicators", List.of(), "sources", List.of("공개된 출처"),
                "tableVersions", List.of(row("kind", "INDUSTRY_PRESSURE", "label", "기존 압력 기준")));
    }

    private static Map<String, Object> site(String name) {
        return row("name", name, "region", "광주 북구", "industry", "제조업", "lat", 35.1, "lng", 126.9, "area_ha", 1,
                "assessedAt", "2026-11-04T12:30:00Z", "location_level", "높음", "priority_first", 2, "priority_check", 1,
                "coreKm", 5, "protectedLayer", true, "protectedAreas", List.of(), "species", List.of(),
                "pressures", List.of(row("name", "수질오염", "score", 4, "level", "H", "source", "기존 ENCORE 출처")),
                "issues", List.of(row("name", "보호종 영향", "group", "FIRST", "evidence", "저장된 근거")),
                "actions", List.of(row("name", "보전 활동", "group_name", "종보전", "mitigation_step", "복원", "difficulty", 2, "expected_effect", 3, "source", "활동 대조표")));
    }

    private static Map<String, Object> mapping(String prefix) {
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (int index = 1; index <= 19; index++) candidates.add(row("code", prefix + index, "title",
                "Non-specialized retail sale with food, beverages or tobacco predominating. ".repeat(2) + prefix + index + "-candidate-end"));
        return row("edition", "ISIC Rev.5", "status", "REQUIRES_ACTIVITY_DETAIL", "requiresActivityDetail", true,
                "candidates", candidates, "provenance", row("versionId", 3, "label", prefix + " 연계 판본", "fileSha256", prefix + "-hash",
                        "sources", Map.of("source", "기준 출처 " + prefix)));
    }

    private static Map<String, Object> row(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) map.put((String) pairs[index], pairs[index + 1]);
        return map;
    }
}
