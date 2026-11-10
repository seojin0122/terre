package kr.terre.domain.report.infrastructure.export;

import static org.assertj.core.api.Assertions.*;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.ByteArrayInputStream;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class RenewalReportScopeWriterTest {
    static Map<String,Object> snapshot(){
        Map<String,Object> s=new LinkedHashMap<>();
        s.put("org",Map.of("name","기업"));s.put("framework",Map.of("name","TNFD","version","v1"));
        s.put("generatedAt","2026-11-10T12:00:00+09:00");
        s.put("coverage",Map.of("total",1,"fulfilled",1,"explained",0,"pct",100,"counts",Map.of("SECURED",1,"OBTAINABLE",0,"CORP_INPUT",0)));
        s.put("scope",Map.of("type","SITE","siteId",7,"siteName","선택 사업장","siteCount",1));
        s.put("sites",List.of(Map.of("id",7,"name","선택 사업장","area_ha",1)));
        s.put("indicators",List.of());s.put("leap",Map.of("basis","TNFD","stages",List.of()));s.put("sources",List.of());
        return s;
    }
    @Test void scopeLabelIsIdenticalInPdfAndExcelAndOldSnapshotsKeepCompanyLabel()throws Exception{
        var scoped=snapshot();
        try(var pdf=new PdfReader(new ReportPdfWriter().export(scoped))){
            StringBuilder text=new StringBuilder();var extractor=new PdfTextExtractor(pdf);
            for(int i=1;i<=pdf.getNumberOfPages();i++)text.append(extractor.getTextFromPage(i));
            assertThat(text.toString().replaceAll("\\s+","")).contains("보고범위:사업장·선택사업장").doesNotContain("보고범위:기업전체");
        }
        try(var xlsx=new XSSFWorkbook(new ByteArrayInputStream(new ReportXlsxWriter().export(scoped)))){
            StringBuilder text=new StringBuilder();for(var row:xlsx.getSheet("요약"))for(var cell:row)text.append(cell.toString());
            assertThat(text.toString()).contains("사업장 · 선택 사업장").doesNotContain("기업 전체 · 등록 사업장");
        }
        scoped.remove("scope");
        assertThat(ReportSites.scopeLine(scoped)).isEqualTo("기업 전체 · 등록 사업장 1곳");
    }
    @Test void screenshotIsAttachedOnlyToItsSelectedSite()throws Exception{
        var bytes=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",bytes);
        var scoped=snapshot();scoped.put("site",Map.of("id",7));scoped.put("mapImage",Base64.getEncoder().encodeToString(bytes.toByteArray()));
        assertThat(pdfText(new ReportPdfWriter().export(scoped))).contains("사업장위치지도");
        scoped.put("site",Map.of("id",8));
        assertThat(pdfText(new ReportPdfWriter().export(scoped))).doesNotContain("사업장위치지도");
    }
    private static String pdfText(byte[] bytes)throws Exception{
        try(var pdf=new PdfReader(bytes)){var extractor=new PdfTextExtractor(pdf);StringBuilder text=new StringBuilder();
            for(int i=1;i<=pdf.getNumberOfPages();i++)text.append(extractor.getTextFromPage(i));
            return text.toString().replaceAll("\\s+","");
        }
    }
}
