package kr.terre.domain.report.infrastructure.export;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kr.terre.domain.report.model.ReportExporter;
import kr.terre.domain.report.model.ReportFormat;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** 저장된 보고서 한 벌을 PDF로 출력한다. 현재 기준표·근거·공간 자료는 다시 읽지 않는다. */
@Component
public class ReportPdfWriter implements ReportExporter {
    private static final Color ACCENT = new Color(0x20, 0x58, 0x53);
    private static final Color INK = new Color(0x25, 0x32, 0x36);
    private static final Color MUTED = new Color(0x55, 0x64, 0x6a);
    private static final Color LINE = new Color(0xda, 0xe2, 0xe0);
    private static final Color SOFT = new Color(0xee, 0xf3, 0xf1);
    private BaseFont regular;
    private BaseFont bold;

    @Override
    public boolean supports(ReportFormat format) { return format == ReportFormat.PDF; }

    @Override
    public byte[] export(Map<String, Object> snapshot) throws IOException {
        Fonts fonts = fonts();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4, 42, 42, 45, 45);
            try {
                PdfWriter writer = PdfWriter.getInstance(document, out);
                writer.setPageEvent(new Footer(fonts.note()));
                document.addTitle("Terre 자연 관련 공시 대응 보고서");
                document.addCreator("Terre");
                document.open();
                write(document, snapshot, fonts);
            } finally {
                document.close();
            }
            return out.toByteArray();
        }
    }

    private static void write(Document doc, Map<String, Object> d, Fonts f) {
        Map<String, Object> org = ReportLabels.map(d.get("org"));
        Map<String, Object> framework = ReportLabels.map(d.get("framework"));
        Map<String, Object> coverage = ReportLabels.map(d.get("coverage"));
        Map<String, Object> counts = ReportLabels.map(coverage.get("counts"));
        List<Map<String, Object>> sites = ReportSites.from(d);
        paragraph(doc, ReportLabels.nz(org.get("name")) + " 자연 관련 공시 대응 보고서", f.title());
        paragraph(doc, ReportLabels.nz(framework.get("name")) + " (" + ReportLabels.nz(framework.get("version")) + ")", f.body());
        paragraph(doc, "생성 기준 시점: " + ReportLabels.withoutFraction(d.get("generatedAt")), f.note());
        paragraph(doc, "보고 범위: "+ReportSites.scopeLine(d), f.note());

        heading(doc, "1. 요약", f);
        PdfPTable summary = table(1.2f, 1.5f, 1.4f, 2.8f);
        header(summary, f, "대응률", "충족", "설명 완료", "근거 분류\n확보완료 / 확보가능 / 기업입력");
        cells(summary, f.body(), rate(coverage), ReportLabels.nz(coverage.get("fulfilled")) + " / "
                + ReportLabels.nz(coverage.get("total")) + "개", ReportLabels.nz(coverage.get("explained")) + "개",
                ReportLabels.nz(counts.get("SECURED")) + " / " + ReportLabels.nz(counts.get("OBTAINABLE"))
                        + " / " + ReportLabels.nz(counts.get("CORP_INPUT")) + "개");
        doc.add(summary);
        paragraph(doc, "대응률은 충족된 근거항목 ÷ 전체 근거항목으로 계산한 근거 준비 수준입니다. 설명 완료는 분자에서 제외하고 분모에는 포함합니다.", f.note());

        heading(doc, "2. TNFD LEAP 요약", f);
        Map<String, Object> leap = ReportLabels.map(d.get("leap"));
        paragraph(doc, ReportLabels.nz(leap.get("basis")), f.note());
        PdfPTable leapTable = table(2.1f, 2.7f, 1.5f, 2.6f);
        header(leapTable, f, "단계", "TNFD 공시 항목", "준비 상태", "확인된 값");
        for (Map<String, Object> stage : ReportLabels.maps(leap.get("stages"))) {
            cells(leapTable, f.body(), stage.get("name"), ReportLabels.list(stage.get("disclosures")).stream()
                    .map(ReportLabels::nz).collect(Collectors.joining(", ")),
                    ReportLabels.nz(stage.get("fulfilled")) + " / " + ReportLabels.nz(stage.get("total")) + "개 충족",
                    stage.get("value"));
        }
        doc.add(leapTable);
        if (ReportLabels.maps(leap.get("stages")).isEmpty()) paragraph(doc, "저장된 LEAP 요약이 없습니다.", f.note());
        paragraph(doc, "저장 당시 확인된 정보를 표시합니다. 다른 공시 기준과 1:1로 대응하지 않습니다.", f.note());

        if (!sites.isEmpty()) {
            doc.newPage();
            heading(doc, "3. 사업장 상세 (" + sites.size() + "곳)", f);
            for (int index = 0; index < sites.size(); index++) {
                if (index > 0) doc.newPage();
                site(doc, sites.get(index), index + 1, f);
                mapImage(doc,d,sites.get(index),f);
            }
        }
        doc.newPage();
        heading(doc, (sites.isEmpty() ? "3" : "4") + ". 근거항목별 근거 (" + ReportLabels.nz(framework.get("name")) + ")", f);
        indicators(doc, d, f);
        heading(doc, "데이터 출처와 표기", f);
        for (Object source : ReportLabels.list(d.get("sources"))) paragraph(doc, ReportLabels.nz(source), f.note());
        for (Map<String, Object> version : ReportLabels.maps(d.get("tableVersions"))) {
            paragraph(doc, "보고서 생성 시점 활성 대조표 " + ReportLabels.of(ReportLabels.TABLE_KIND, version.get("kind"))
                    + ": " + ReportLabels.nz(version.get("label")), f.note());
        }
        paragraph(doc, "Potential은 업종·위치 기반 값, 추정값, 아직 검증하지 않은 자기 보고를 뜻합니다. 기업 입력이나 첨부만으로 Verified가 되지는 않습니다. 값이 없으면 숫자 0과 구분해 ‘데이터 없음’으로 표시합니다.", f.note());
        Map<String, Object> notice = ReportLabels.map(d.get("conflictNotice"));
        heading(doc, ReportLabels.present(notice.get("title")) ? String.valueOf(notice.get("title")) : "이해상충 고지", f);
        if (notice.isEmpty()) {
            paragraph(doc, "이 보고서의 저장본에는 이해상충 고지가 보존되지 않았습니다.", f.body());
        } else {
            for (Object line : ReportLabels.list(notice.get("body"))) paragraph(doc, ReportLabels.nz(line), f.body());
        }
    }

    private static void mapImage(Document doc,Map<String,Object> snapshot,Map<String,Object> site,Fonts f) {
        if(!(snapshot.get("mapImage") instanceof String encoded) || encoded.length()>12_000_000) return;
        Map<String,Object> mapped=ReportLabels.map(snapshot.get("site"));
        if(mapped.get("id")==null || site.get("id")==null || !mapped.get("id").toString().equals(site.get("id").toString())) return;
        try {
            byte[] bytes=java.util.Base64.getDecoder().decode(encoded);
            com.lowagie.text.Image image=com.lowagie.text.Image.getInstance(bytes);
            if(image.getWidth()<=0 || image.getHeight()<=0 || image.getWidth()*image.getHeight()>15_000_000) return;
            paragraph(doc,"사업장 위치 지도",f.bold());
            image.scaleToFit(500,320);doc.add(image);
        } catch(java.io.IOException | IllegalArgumentException ex) {
            // An unavailable optional screenshot must not invalidate the stored report evidence.
        }
    }

    private static void site(Document doc, Map<String, Object> site, int index, Fonts f) {
        heading(doc, "3." + index + " 사업장: " + ReportLabels.nz(site.get("name")), f);
        PdfPTable profile = table(1.2f, 4.8f);
        keyValue(profile, f, "위치", site.get("region"));
        keyValue(profile, f, "좌표", coordinate(site.get("lat")) + " N / " + coordinate(site.get("lng")) + " E");
        keyValue(profile, f, "업종", site.get("industry"));
        keyValue(profile, f, "부지 면적", ReportLabels.siteArea(site.get("area_ha")));
        doc.add(profile);
        for (String key : List.of("industryMappingAtExport", "industryMappingAtAssessment")) {
            List<String> lines = ReportTexts.mappingLines(site.get(key));
            if (!lines.isEmpty()) {
                paragraph(doc, key.equals("industryMappingAtExport") ? "보고서 생성 시점 국제 업종 연결" : "진단 당시 국제 업종 연결", f.bold());
                for (String line : lines) paragraph(doc, line, f.body());
            }
        }
        if (site.containsKey("industryMappingAtExport") || site.containsKey("industryMappingAtAssessment")) {
            paragraph(doc, ReportTexts.PRESSURE_REFERENCE_NOTE, f.note());
        }
        if (!(site.get("pressures") instanceof List<?>)) {
            paragraph(doc, ReportLabels.nz(site.getOrDefault("diagnosisNotice", "아직 진단하지 않은 사업장입니다. 기본 정보만 포함했습니다.")), f.note());
            return;
        }
        PdfPTable diagnosis = table(1.4f, 4.6f);
        keyValue(diagnosis, f, "진단 시각", ReportLabels.withoutFraction(site.get("assessedAt")));
        keyValue(diagnosis, f, "위치 민감도", site.get("location_level"));
        keyValue(diagnosis, f, "우선 확인 / 확인", ReportLabels.nz(site.get("priority_first")) + " / " + ReportLabels.nz(site.get("priority_check")) + "건");
        String tables = ReportLabels.assessmentTables(site);
        if (!tables.isEmpty()) keyValue(diagnosis, f, "진단에 사용한 대조표", tables);
        String radius = site.get("coreKm") == null ? "기준 반경" : "반경 " + site.get("coreKm") + " km";
        keyValue(diagnosis, f, "기준 반경", site.get("coreKm") == null ? null : site.get("coreKm") + " km");
        keyValue(diagnosis, f, radius + " 보호지역", Boolean.FALSE.equals(site.get("protectedLayer"))
                || !(site.get("protectedAreas") instanceof List<?>) ? null : ReportLabels.maps(site.get("protectedAreas")).size() + "곳");
        keyValue(diagnosis, f, radius + " 보호종 기록", site.get("species") instanceof List<?>
                ? ReportLabels.maps(site.get("species")).size() + "종 (관측 기록)" : null);
        if (site.containsKey("nearestSensitiveAreaM")) keyValue(diagnosis, f, "최근접 민감 지역 거리",
                site.get("nearestSensitiveAreaM") instanceof Number
                        ? ReportLabels.evidenceValue(Map.of("valueNum", site.get("nearestSensitiveAreaM"), "unit", "m")) : null);
        doc.add(diagnosis);
        if (!(site.get("protectedAreas") instanceof List<?>)) paragraph(doc, "진단에 보호지역 상세 목록이 저장되지 않았습니다.", f.note());

        List<Map<String, Object>> protectedAreas = ReportLabels.maps(site.get("protectedAreas"));
        if (!protectedAreas.isEmpty()) {
            paragraph(doc, "보호지역", f.bold());
            PdfPTable table = table(3.6f, 1.4f, 1.5f);
            header(table, f, "보호지역 / 종류", "거리", radius + " 안 면적");
            for (Map<String, Object> area : protectedAreas) cells(table, f.body(), ReportLabels.nz(area.get("name"))
                    + (area.get("kind_name") == null ? "" : " (" + area.get("kind_name") + ")"), ReportLabels.km(area.get("distance_m")),
                    area.get("overlap_5km_m2") == null ? null : ReportLabels.ha(area.get("overlap_5km_m2")));
            doc.add(table);
        }
        paragraph(doc, "자연 압력 수준 (업종 기반 값 · Potential)", f.bold());
        PdfPTable pressures = table(2.5f, 0.9f, 1.2f, 3.8f);
        header(pressures, f, "압력 (ENCORE)", "점수", "수준", "출처");
        for (Map<String, Object> pressure : ReportLabels.maps(site.get("pressures"))) cells(pressures, f.body(), pressure.get("name"),
                pressure.get("score"), ReportLabels.of(ReportLabels.LEVEL, pressure.get("level")), pressure.get("source"));
        doc.add(pressures);
        paragraph(doc, "이슈별 확인 우선 그룹", f.bold());
        PdfPTable issues = table(1.2f, 2.1f, 4.7f);
        header(issues, f, "확인 우선 그룹", "이슈", "근거");
        for (Map<String, Object> issue : ReportLabels.maps(site.get("issues"))) cells(issues, f.body(),
                ReportLabels.of(ReportLabels.ISSUE_GROUP, issue.get("group")), issue.get("name"), issue.get("evidence"));
        doc.add(issues);
        List<Map<String, Object>> actions = ReportLabels.maps(site.get("actions"));
        if (!actions.isEmpty()) {
            paragraph(doc, "추천 활동", f.bold());
            PdfPTable table = table(2.1f, 1.4f, 1.2f, 2.5f);
            header(table, f, "활동", "그룹 / 완화 위계", "난이도 / 기대효과", "출처");
            for (Map<String, Object> action : actions) cells(table, f.body(), action.get("name"),
                    ReportLabels.nz(action.get("group_name")) + " / " + ReportLabels.nz(action.get("mitigation_step")),
                    ReportLabels.nz(action.get("difficulty")) + " / " + ReportLabels.nz(action.get("expected_effect")), action.get("source"));
            doc.add(table);
        }
    }

    private static void indicators(Document doc, Map<String, Object> d, Fonts f) {
        PdfPTable table = table(1.1f, 2.2f, 1.2f, 4.5f);
        header(table, f, "공시 항목", "근거항목", "분류 / 상태", "근거 / 출처");
        for (Map<String, Object> item : ReportLabels.maps(d.get("indicators"))) {
            String disclosure = ReportLabels.nz(item.getOrDefault("disclosureCode", item.get("code")));
            String name = (ReportLabels.present(item.get("disclosureName")) ? item.get("disclosureName") + "\n" : "") + ReportLabels.nz(item.get("name"));
            String state = ReportLabels.of(ReportLabels.STATE, item.get("state"));
            String overall = state + "\n" + ReportLabels.of(ReportLabels.STATUS, item.get("status"));
            List<Map<String, Object>> evidence = ReportLabels.maps(item.get("evidence"));
            List<Map<String, Object>> sites = ReportLabels.sites(item);
            Map<String, Object> explanation = ReportLabels.map(item.get("explanation"));
            if (evidence.isEmpty() && sites.isEmpty() && explanation.isEmpty()) cells(table, f.body(), disclosure, name, overall, item.get("hint"));
            if (!explanation.isEmpty()) cells(table, f.body(), disclosure, name, overall, "설명 완료 · " + ReportLabels.explanation(explanation));
            for (Map<String, Object> site : sites) {
                Map<String, Object> reason = ReportLabels.map(site.get("explanation"));
                if (reason.isEmpty() && evidence.stream().anyMatch(e -> siteForEvidence(e, sites) == site)) continue;
                cells(table, f.body(), disclosure, name, state + "\n" + ReportLabels.of(ReportLabels.STATUS, site.get("status")),
                        "[" + ReportLabels.nz(site.get("siteName")) + "]\n" + (reason.isEmpty()
                                ? ReportLabels.nz(item.get("hint")) : "설명 완료 · " + ReportLabels.explanation(reason)));
            }
            for (Map<String, Object> e : evidence) {
                Map<String, Object> site = siteForEvidence(e, sites);
                Object siteName = e.get("siteName") == null && site != null ? site.get("siteName") : e.get("siteName");
                cells(table, f.body(), disclosure, name, site == null ? overall
                        : state + "\n" + ReportLabels.of(ReportLabels.STATUS, site.get("status")), evidenceText(e, siteName));
            }
        }
        doc.add(table);
        if (ReportLabels.maps(d.get("indicators")).isEmpty()) paragraph(doc, "저장된 근거항목이 없습니다.", f.note());
    }

    private static String evidenceText(Map<String, Object> e, Object siteName) {
        StringBuilder text = new StringBuilder();
        if (ReportLabels.present(siteName)) text.append('[').append(siteName).append("]\n");
        Object value = ReportLabels.evidenceValue(e);
        if (ReportLabels.present(value)) text.append(value).append('\n');
        if (ReportLabels.present(e.get("fileName"))) text.append("첨부 파일: ").append(e.get("fileName")).append('\n');
        if (ReportLabels.present(e.get("sourceLabel"))) text.append("출처: ").append(e.get("sourceLabel")).append('\n');
        text.append("신뢰도: ").append(ReportLabels.of(ReportLabels.VERIFICATION, e.get("verification")));
        if (e.get("updatedAt") != null) text.append("\n갱신: ").append(ReportLabels.withoutFraction(e.get("updatedAt")));
        return text.toString();
    }

    private static Map<String, Object> siteForEvidence(Map<String, Object> evidence, List<Map<String, Object>> sites) {
        Object id = evidence.get("siteId");
        if (id != null) return sites.stream().filter(site -> site.get("siteId") != null
                && String.valueOf(id).equals(String.valueOf(site.get("siteId")))).findFirst().orElse(null);
        Object name = evidence.get("siteName");
        if (!ReportLabels.present(name)) return null;
        List<Map<String, Object>> matches = sites.stream().filter(site -> name.equals(site.get("siteName"))).toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }

    private static String rate(Map<String, Object> coverage) {
        if (!(coverage.get("total") instanceof Number total) || total.doubleValue() <= 0 || !(coverage.get("pct") instanceof Number pct)) return ReportLabels.NO_DATA;
        return new BigDecimal(pct.toString()).setScale(0, java.math.RoundingMode.HALF_UP).toPlainString() + "%";
    }

    private static String coordinate(Object value) {
        return value instanceof Number number ? java.math.BigDecimal.valueOf(number.doubleValue())
                .setScale(4, java.math.RoundingMode.HALF_UP).toPlainString() : ReportLabels.NO_DATA;
    }

    private synchronized Fonts fonts() throws IOException {
        if (regular == null || bold == null) {
            BaseFont loadedRegular = loadFont("fonts/NanumGothic-Regular.ttf");
            BaseFont loadedBold = loadFont("fonts/NanumGothic-Bold.ttf");
            regular = loadedRegular;
            bold = loadedBold;
        }
        return new Fonts(new Font(bold, 18, Font.NORMAL, INK), new Font(bold, 12, Font.NORMAL, ACCENT),
                new Font(regular, 9, Font.NORMAL, INK), new Font(bold, 9, Font.NORMAL, INK), new Font(regular, 8, Font.NORMAL, MUTED));
    }

    private static BaseFont loadFont(String path) throws IOException {
        try (InputStream stream = new ClassPathResource(path).getInputStream()) {
            return BaseFont.createFont(path.substring(path.lastIndexOf('/') + 1), BaseFont.IDENTITY_H,
                    BaseFont.EMBEDDED, true, stream.readAllBytes(), null);
        }
    }

    private static PdfPTable table(float... widths) {
        PdfPTable table = new PdfPTable(widths);
        table.setWidthPercentage(100);
        table.setSpacingBefore(5);
        table.setSpacingAfter(7);
        table.setSplitRows(true);
        table.setSplitLate(false);
        return table;
    }

    private static void header(PdfPTable table, Fonts f, String... values) {
        for (String value : values) {
            PdfPCell cell = cell(value, f.bold());
            cell.setBackgroundColor(SOFT);
            table.addCell(cell);
        }
        table.setHeaderRows(1);
    }

    private static void cells(PdfPTable table, Font font, Object... values) {
        for (Object value : values) table.addCell(cell(ReportLabels.nz(value), font));
    }

    private static void keyValue(PdfPTable table, Fonts f, String key, Object value) {
        PdfPCell label = cell(key, f.bold());
        label.setBackgroundColor(SOFT);
        table.addCell(label);
        table.addCell(cell(ReportLabels.nz(value), f.body()));
    }

    private static PdfPCell cell(String value, Font font) {
        PdfPCell cell = new PdfPCell(phrase(value, font));
        cell.setPadding(6);
        cell.setBorderColor(LINE);
        cell.setVerticalAlignment(Element.ALIGN_TOP);
        cell.setLeading(0, 1.4f);
        return cell;
    }

    private static Phrase phrase(String value, Font font) {
        Chunk chunk = new Chunk(value, font);
        // 공백 없는 긴 식별자·사용자 입력도 셀 바깥으로 넘치지 않게 한다.
        chunk.setSplitCharacter((start, current, end, chars, chunks) -> {
            if (Character.isWhitespace(chars[current]) || chars[current] == '-' || chars[current] >= 0x2e80) return true;
            int wordStart = current;
            while (wordStart > start && !Character.isWhitespace(chars[wordStart - 1]) && chars[wordStart - 1] != '-') wordStart--;
            return current - wordStart >= 35;
        });
        return new Phrase(chunk);
    }

    private static void paragraph(Document doc, String value, Font font) {
        Paragraph paragraph = new Paragraph(phrase(value, font));
        paragraph.setLeading(0, 1.45f);
        paragraph.setSpacingBefore(3);
        paragraph.setSpacingAfter(4);
        doc.add(paragraph);
    }

    private static void heading(Document doc, String value, Fonts f) {
        Paragraph paragraph = new Paragraph(value, f.heading());
        paragraph.setSpacingBefore(12);
        paragraph.setSpacingAfter(7);
        paragraph.setKeepTogether(true);
        doc.add(paragraph);
    }

    private record Fonts(Font title, Font heading, Font body, Font bold, Font note) {}

    private static final class Footer extends PdfPageEventHelper {
        private final Font font;
        private Footer(Font font) { this.font = font; }
        @Override public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte canvas = writer.getDirectContent();
            ColumnText.showTextAligned(canvas, Element.ALIGN_LEFT, new Phrase("Terre · 자연 관련 공시 대응 보고서", font), document.left(), 25, 0);
            ColumnText.showTextAligned(canvas, Element.ALIGN_RIGHT, new Phrase(String.valueOf(writer.getPageNumber()), font), document.right(), 25, 0);
        }
    }
}
