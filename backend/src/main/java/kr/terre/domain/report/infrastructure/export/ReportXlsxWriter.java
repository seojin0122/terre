package kr.terre.domain.report.infrastructure.export;

import kr.terre.domain.report.model.ReportExporter;
import kr.terre.domain.report.model.ReportFormat;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

/**
 * 보고서 스냅샷(JSON) → Excel. 시트: 요약 · 지표별 근거 · 사업장 진단(진단했을 때) · 출처.
 * 대응률은 값이 아니라 식(B5/B4)으로 넣어서, 받은 사람이 계산을 확인할 수 있게 한다.
 */
@Component
public class ReportXlsxWriter implements ReportExporter {

    @Override
    public boolean supports(ReportFormat format) {
        return format == ReportFormat.XLSX;
    }

    /** 저장된 스냅샷만 읽어 Excel을 만든다. 현재 DB나 외부 자료를 다시 조회하지 않는다. */
    @Override
    public byte[] export(Map<String, Object> d) throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream os = new ByteArrayOutputStream()) {
            Font hf = wb.createFont();
            hf.setBold(true);
            hf.setFontName("Arial");
            CellStyle hs = wb.createCellStyle();
            hs.setFont(hf);
            hs.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            hs.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            CellStyle wrap = wb.createCellStyle();
            wrap.setWrapText(true);
            wrap.setVerticalAlignment(VerticalAlignment.TOP);
            Font bf = wb.createFont();
            bf.setFontName("Arial");
            wrap.setFont(bf);

            Map<String, Object> org = ReportLabels.map(d.get("org")), fw = ReportLabels.map(d.get("framework")),
                    cov = ReportLabels.map(d.get("coverage")), counts = ReportLabels.map(cov.get("counts")),
                    leap = ReportLabels.map(d.get("leap"));
            List<Map<String, Object>> reportSites = ReportSites.from(d);

            // 요약: B4 = 전체 근거항목, B5 = 충족 (대응률 식이 이 칸을 쓴다)
            Sheet s1 = wb.createSheet("요약");
            int r = 0;
            r = kv(s1, r, hs, wrap, "기업", org.get("name"));
            r = kv(s1, r, hs, wrap, "공시 기준", fw.get("name") + " (" + fw.get("version") + ")");
            r = kv(s1, r, hs, wrap, "기준 시점", d.get("generatedAt") + " (내보낸 시점으로 고정)");
            r = kv(s1, r, hs, wrap, "전체 근거항목", cov.get("total"));
            r = kv(s1, r, hs, wrap, "충족", cov.get("fulfilled"));
            r = kv(s1, r, hs, wrap, "설명 완료", cov.get("explained"));
            r = kv(s1, r, hs, wrap, "근거 분류: 확보완료", counts.get("SECURED"));
            r = kv(s1, r, hs, wrap, "근거 분류: 확보가능", counts.get("OBTAINABLE"));
            r = kv(s1, r, hs, wrap, "근거 분류: 기업입력", counts.get("CORP_INPUT"));
            Row pr = s1.createRow(r++);
            cell(pr, 0, "대응률", hs);
            Cell rate = pr.createCell(1);
            if (cov.get("total") instanceof Number total && total.doubleValue() > 0
                    && cov.get("fulfilled") instanceof Number) {
                rate.setCellFormula("IFERROR(B5/B4,0)");
            } else {
                rate.setCellValue(ReportLabels.NO_DATA);
            }
            CellStyle pct = wb.createCellStyle();
            pct.setDataFormat(wb.createDataFormat().getFormat("0%"));
            pr.getCell(1).setCellStyle(pct);
            r = kv(s1, r, hs, wrap, "계산식", "대응률 = 충족 ÷ 전체 근거항목 (B5/B4). 공시 통과 확률이 아니라 근거 준비 수준");
            if (d.get("sites") instanceof List<?>) {
                r = kv(s1, r, hs, wrap, "보고 범위", "기업 전체 · 등록 사업장 " + reportSites.size() + "곳");
            }
            r++;
            r = kv(s1, r, hs, wrap, "TNFD LEAP 요약", leap.get("basis") + " · 값은 위치 · 면적처럼 확인되는 것만 채웁니다");
            for (Map<String, Object> st : ReportLabels.maps(leap.get("stages"))) {
                r = kv(s1, r, hs, wrap, String.valueOf(st.get("name")), ReportLabels.list(st.get("disclosures")).stream()
                        .map(ReportLabels::nz).collect(java.util.stream.Collectors.joining(", "))
                        + " · " + st.get("fulfilled") + " / " + st.get("total") + "개 충족" + (st.get("value") == null ? "" : " · " + st.get("value")));
            }
            s1.setColumnWidth(0, 18 * 256);
            s1.setColumnWidth(1, 90 * 256);

            // 근거항목별 근거: 근거 한 건이 한 줄 (근거가 없는 근거항목은 안내 문장이나 설명 완료 사유로 한 줄)
            Sheet s2 = wb.createSheet("근거항목별 근거");
            String[] cols = {"공시 기준", "공시 항목", "근거항목", "영역", "근거 분류 · 충족", "근거 내용", "출처", "신뢰도", "첨부 파일", "사업장", "갱신"};
            Row h = s2.createRow(0);
            for (int i = 0; i < cols.length; i++) {
                cell(h, i, cols[i], hs);
            }
            int rr = 1;
            for (Map<String, Object> x : ReportLabels.maps(d.get("indicators"))) {
                List<Map<String, Object>> evs = ReportLabels.maps(x.get("evidence"));
                List<Map<String, Object>> indicatorSites = ReportLabels.sites(x);
                String disclosure = x.getOrDefault("disclosureCode", x.get("code")) + " " + (x.get("disclosureName") == null ? "" : x.get("disclosureName"));
                String state = ReportLabels.of(ReportLabels.STATE, x.get("state")) + " · " + ReportLabels.of(ReportLabels.STATUS, x.get("status"));
                Map<String, Object> ex = x.get("explanation") instanceof Map<?, ?> ? ReportLabels.map(x.get("explanation")) : null;
                if (evs.isEmpty() && ex == null && indicatorSites.isEmpty()) {
                    fill(s2.createRow(rr++), wrap, fw.get("code"), disclosure, x.get("name"), x.get("pillar"), state, x.get("hint"),
                            "", "", "", "", "");
                }
                if (ex != null) {
                    fill(s2.createRow(rr++), wrap, fw.get("code"), disclosure, x.get("name"), x.get("pillar"), state,
                            "설명 완료 · " + ReportLabels.explanation(ex), "", "", "", "", "");
                }
                for (Map<String, Object> st : indicatorSites) {
                    Map<String, Object> se = st.get("explanation") instanceof Map<?, ?> ? ReportLabels.map(st.get("explanation")) : null;
                    // 사업장 근거는 아래에서 한 건씩 출력한다. 같은 사업장의 빈 안내 행을 더 만들지 않는다.
                    if (se == null && evs.stream().anyMatch(e -> siteForEvidence(e, indicatorSites) == st)) continue;
                    fill(s2.createRow(rr++), wrap, fw.get("code"), disclosure, x.get("name"), x.get("pillar"),
                            ReportLabels.of(ReportLabels.STATE, x.get("state")) + " · " + ReportLabels.of(ReportLabels.STATUS, st.get("status")),
                            se == null ? x.get("hint") : "설명 완료 · " + ReportLabels.explanation(se), "", "", "", st.get("siteName"), "");
                }
                for (Map<String, Object> e : evs) {
                    Map<String, Object> evidenceSite = siteForEvidence(e, indicatorSites);
                    String evidenceState = evidenceSite == null ? state : ReportLabels.of(ReportLabels.STATE, x.get("state"))
                            + " · " + ReportLabels.of(ReportLabels.STATUS, evidenceSite.get("status"));
                    Row row = s2.createRow(rr++);
                    fill(row, wrap, fw.get("code"), disclosure, x.get("name"), x.get("pillar"), evidenceState,
                            ReportLabels.evidenceValue(e), e.get("sourceLabel"), ReportLabels.of(ReportLabels.VERIFICATION, e.get("verification")),
                            e.get("fileName"), e.get("siteName") == null && evidenceSite != null
                                    ? evidenceSite.get("siteName") : e.get("siteName"), ReportLabels.withoutFraction(e.get("updatedAt")));
                }
            }
            int[] w = {10, 10, 28, 12, 10, 70, 40, 10, 24, 16, 18};
            for (int i = 0; i < w.length; i++) {
                s2.setColumnWidth(i, w[i] * 256);
            }
            s2.createFreezePane(0, 1);
            s2.setAutoFilter(new CellRangeAddress(0, Math.max(1, rr - 1), 0, cols.length - 1));

            if (!reportSites.isEmpty()) {
                Sheet s3 = wb.createSheet("사업장 진단");
                s3.setColumnWidth(0, 34 * 256);
                s3.setColumnWidth(3, 70 * 256);
                int k = 0;
                for (Map<String, Object> site : reportSites) {
                    k = siteInfo(s3, k, hs, wrap, "사업장", site.get("name"));
                    k = siteInfo(s3, k, hs, wrap, "위치", site.get("region"));
                    k = siteInfo(s3, k, hs, wrap, "업종", site.get("industry"));
                    for (String key : List.of("industryMappingAtExport", "industryMappingAtAssessment")) {
                        var mapping = ReportTexts.mappingLines(site.get(key));
                        for (int m = 0; m < mapping.size(); m++) {
                            k = siteInfo(s3, k, hs, wrap, m == 0
                                    ? (key.equals("industryMappingAtExport") ? "생성 시점 국제 업종" : "진단 당시 국제 업종") : "", mapping.get(m));
                        }
                    }
                    if (site.containsKey("industryMappingAtExport") || site.containsKey("industryMappingAtAssessment")) {
                        k = siteInfo(s3, k, hs, wrap, "압력 산정 기준", ReportTexts.PRESSURE_REFERENCE_NOTE);
                    }
                    k = siteInfo(s3, k, hs, wrap, "부지 면적", ReportLabels.siteArea(site.get("area_ha")));
                    if (site.get("pressures") == null) {
                        k = siteInfo(s3, k, hs, wrap, "진단 상태", site.getOrDefault("diagnosisNotice",
                                "아직 진단하지 않은 사업장입니다. 기본 정보만 포함했습니다."));
                        k += 2;
                        continue;
                    }
                    k = siteInfo(s3, k, hs, wrap, "진단 시각", ReportLabels.withoutFraction(ReportLabels.nz(site.get("assessedAt"))));
                    String assessmentTables = ReportLabels.assessmentTables(site);
                    if (!assessmentTables.isEmpty()) k = siteInfo(s3, k, hs, wrap, "진단에 사용한 대조표", assessmentTables);
                    k = siteInfo(s3, k, hs, wrap, "위치 민감도", site.get("location_level"));
                    k = siteInfo(s3, k, hs, wrap, "우선 확인 이슈", site.get("priority_first"));
                    String coreKm = site.get("coreKm") == null ? null : String.valueOf(site.get("coreKm"));
                    String radiusLabel = coreKm == null ? "기준 반경" : "반경 " + coreKm + " km";
                    List<Map<String, Object>> protectedAreas = ReportLabels.maps(site.get("protectedAreas"));
                    List<Map<String, Object>> species = ReportLabels.maps(site.get("species"));
                    k = siteInfo(s3, k, hs, wrap, "기준 반경", coreKm == null ? null : coreKm + " km");
                    k = siteInfo(s3, k, hs, wrap, radiusLabel + " 보호지역",
                            Boolean.FALSE.equals(site.get("protectedLayer")) || !(site.get("protectedAreas") instanceof List<?>)
                                    ? ReportLabels.NO_DATA : protectedAreas.size());
                    k = siteInfo(s3, k, hs, wrap, radiusLabel + " 보호종 기록",
                            site.get("species") instanceof List<?> ? species.size() : ReportLabels.NO_DATA);
                    if (site.containsKey("nearestSensitiveAreaM")) {
                        Object nearest = site.get("nearestSensitiveAreaM");
                        k = siteInfo(s3, k, hs, wrap, "가장 가까운 민감 지역 거리", nearest instanceof Number
                                ? ReportLabels.evidenceValue(Map.of("valueNum", nearest, "unit", "m")) : ReportLabels.NO_DATA);
                    }
                    if (!(site.get("protectedAreas") instanceof List<?>)) {
                        k = siteInfo(s3, k, hs, wrap, "보호지역 상세", "진단에 보호지역 상세 목록이 저장되지 않았습니다.");
                    }
                    k++;
                    Row protectedHeader = s3.createRow(k++);
                    fill(protectedHeader, hs, "보호지역", "종류", "거리", (coreKm == null ? "기준 반경" : coreKm + " km") + " 안 면적");
                    for (Map<String, Object> area : protectedAreas) {
                        fill(s3.createRow(k++), wrap, area.get("name"), area.get("kind_name"), ReportLabels.km(area.get("distance_m")),
                                area.get("overlap_5km_m2") == null ? ReportLabels.NO_DATA : ReportLabels.ha(area.get("overlap_5km_m2")));
                    }
                    k++;
                    Row ph = s3.createRow(k++);
                    cell(ph, 0, "압력", hs);
                    cell(ph, 1, "점수", hs);
                    cell(ph, 2, "수준", hs);
                    cell(ph, 3, "출처(업종 기반 값 · Potential)", hs);
                    for (Map<String, Object> p : ReportLabels.maps(site.get("pressures"))) {
                        fill(s3.createRow(k++), wrap, p.get("name"), p.get("score"),
                                ReportLabels.of(ReportLabels.LEVEL, p.get("level")), p.get("source"));
                    }
                    k++;
                    Row ih = s3.createRow(k++);
                    cell(ih, 0, "이슈", hs);
                    cell(ih, 1, "순서", hs);
                    cell(ih, 2, "확인 우선 그룹", hs);
                    cell(ih, 3, "근거", hs);
                    for (Map<String, Object> i : ReportLabels.maps(site.get("issues"))) {
                        fill(s3.createRow(k++), wrap, i.get("name"), i.get("rank"),
                                ReportLabels.of(ReportLabels.ISSUE_GROUP, i.get("group")), i.get("evidence"));
                    }
                    k++;
                    Row ah = s3.createRow(k++);
                    cell(ah, 0, "추천 활동", hs);
                    cell(ah, 1, "그룹", hs);
                    cell(ah, 2, "완화 위계", hs);
                    cell(ah, 3, "난이도 · 기대효과", hs);
                    for (Map<String, Object> a : ReportLabels.maps(site.get("actions"))) {
                        fill(s3.createRow(k++), wrap, a.get("name"), a.get("group_name"), a.get("mitigation_step"),
                                "난이도 " + a.get("difficulty") + " · 기대효과 " + a.get("expected_effect"));
                    }
                    k += 2;
                }
            }
            Sheet s4 = wb.createSheet("출처");
            int q = 0;
            for (Object s : ReportLabels.list(d.get("sources"))) {
                fill(s4.createRow(q++), wrap, s);
            }
            for (Map<String, Object> v : ReportLabels.maps(d.get("tableVersions"))) {
                fill(s4.createRow(q++), wrap, "보고서 생성 시점 활성 대조표 " + ReportLabels.of(ReportLabels.TABLE_KIND, v.get("kind")) + ": " + ReportLabels.nz(v.get("label")));
            }
            // PDF와 같은 생성 시점의 고지를 출력한다. 고지가 없는 과거 저장본에 현재 문구를 소급하지 않는다.
            Map<String, Object> notice = ReportLabels.map(d.get("conflictNotice"));
            if (!notice.isEmpty()) {
                fill(s4.createRow(q++), wrap, ReportLabels.nz(notice.get("title")));
                for (Object paragraph : ReportLabels.list(notice.get("body"))) fill(s4.createRow(q++), wrap, paragraph);
            }
            s4.setColumnWidth(0, 120 * 256);
            wb.setForceFormulaRecalculation(true);
            // 수식을 재계산하지 않는 미리보기에서도 저장 시점의 대응률이 보이도록 캐시 값을 함께 쓴다.
            wb.getCreationHelper().createFormulaEvaluator().evaluateAll();
            wb.write(os);
            return os.toByteArray();
        }
    }

    /** 사업장 번호로 연결한다. 번호 없는 과거 저장본은 이름이 유일할 때만 연결한다. */
    private static Map<String, Object> siteForEvidence(Map<String, Object> evidence, List<Map<String, Object>> sites) {
        Object id = evidence.get("siteId");
        if (id != null) {
            return sites.stream().filter(site -> site.get("siteId") != null
                    && String.valueOf(id).equals(String.valueOf(site.get("siteId"))))
                    .findFirst().orElse(null);
        }
        Object name = evidence.get("siteName");
        if (name == null || String.valueOf(name).isBlank()) return null;
        List<Map<String, Object>> matches = sites.stream().filter(site -> name.equals(site.get("siteName"))).toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }

    /** 기본정보 값만 B:D로 펼쳐서, 아래 표의 점수·수준 열 너비는 그대로 둔다. */
    private static int siteInfo(Sheet s, int r, CellStyle hs, CellStyle body, String k, Object v) {
        int next = kv(s, r, hs, body, k, v);
        s.addMergedRegion(new CellRangeAddress(r, r, 1, 3));
        // Excel은 병합된 셀의 높이를 자동 조정하지 않으므로 줄바꿈을 고려해 높이를 확보한다.
        double width = (s.getColumnWidth(1) + s.getColumnWidth(2) + s.getColumnWidth(3)) / 256.0 - 4;
        String text = v == null ? ReportLabels.NO_DATA : String.valueOf(v);
        int lines = 0;
        for (String line : text.split("\\R", -1)) {
            int units = line.codePoints().map(cp -> cp > 0xff ? 2 : 1).sum();
            lines += Math.max(1, (int) Math.ceil(units / width));
        }
        s.getRow(r).setHeightInPoints(Math.min(409, Math.max(24, lines * 15 + 8)));
        return next;
    }

    /** 이름(머리 칸) · 값 한 줄. 숫자는 숫자 칸으로, 값이 없으면 "데이터 없음" */
    private static int kv(Sheet s, int r, CellStyle hs, CellStyle body, String k, Object v) {
        Row row = s.createRow(r);
        cell(row, 0, k, hs);
        Cell c = row.createCell(1);
        if (v instanceof Number n) {
            c.setCellValue(n.doubleValue());
        } else {
            c.setCellValue(v == null ? ReportLabels.NO_DATA : String.valueOf(v));
        }
        c.setCellStyle(body);
        return r + 1;
    }

    private static void cell(Row r, int i, String v, CellStyle s) {
        Cell c = r.createCell(i);
        c.setCellValue(v);
        c.setCellStyle(s);
    }

    /** 한 줄을 왼쪽부터 채운다. 숫자는 숫자 칸으로, 값이 없으면 빈칸 */
    private static void fill(Row r, CellStyle s, Object... vals) {
        for (int i = 0; i < vals.length; i++) {
            Cell c = r.createCell(i);
            Object v = vals[i];
            if (v instanceof Number n) {
                c.setCellValue(n.doubleValue());
            } else {
                c.setCellValue(v == null ? "" : String.valueOf(v));
            }
            c.setCellStyle(s);
        }
    }
}
