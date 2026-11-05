package kr.terre.domain.evidence.infrastructure;

import static org.assertj.core.api.Assertions.*;
import com.lowagie.text.Document;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OpenPdfMaterialReaderTest {
    @TempDir Path dir;
    private final OpenPdfMaterialReader reader=new OpenPdfMaterialReader();
    @Test void 실제쪽수를_읽고_500쪽초과도_원본보관은_허용한다() throws Exception {
        var path=dir.resolve("long.pdf");
        try(var output=Files.newOutputStream(path)) {
            var doc=new Document();PdfWriter.getInstance(doc,output);doc.open();
            for(int i=1;i<=501;i++) { if(i>1) doc.newPage();doc.add(new Paragraph("Synthetic page "+i)); }
            doc.close();
        }
        assertThat(reader.pageCount(path)).isEqualTo(501);
    }
    @Test void 서명만_PDF인_손상원본을_거절한다() throws Exception {
        var path=dir.resolve("broken.pdf");Files.writeString(path,"%PDF-1.7 synthetic damaged");
        assertThatThrownBy(()->reader.pageCount(path)).hasFieldOrPropertyWithValue("errorCode",ErrorCode.INVALID_REQUEST);
    }
    @Test void 암호원본을_거절한다() throws Exception {
        var path=dir.resolve("locked.pdf");
        try(var input=getClass().getResourceAsStream("/fixtures/material-encrypted-synthetic.pdf")) {
            Files.copy(input,path);
        }
        for(int i=0;i<3;i++) assertThatThrownBy(()->reader.pageCount(path)).hasFieldOrPropertyWithValue("errorCode",ErrorCode.INVALID_REQUEST);
    }
    @ParameterizedTest @Timeout(5)
    @ValueSource(strings={"/Kids [] /Count 1", "/Kids [3 0 R] /Count 2", "/Kids [2 0 R] /Count 1",
            "/Kids [3 0 R 3 0 R] /Count 2"})
    void 쪽수만_선언한_빈트리_허위쪽수_순환_중복페이지를_거절한다(String root) throws Exception {
        var path=dir.resolve("invalid-tree.pdf");
        Files.write(path,pageTreePdf(root,"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 200] >>"));
        assertThatThrownBy(()->reader.pageCount(path)).hasFieldOrPropertyWithValue("errorCode",ErrorCode.INVALID_REQUEST);
    }
    @Test void 정상적인_중첩_페이지_트리도_실제쪽수로_읽는다() throws Exception {
        var path=dir.resolve("nested-tree.pdf");
        Files.write(path,pageTreePdf("/Kids [3 0 R] /Count 1",
                "<< /Type /Pages /Parent 2 0 R /Kids [4 0 R] /Count 1 >>",
                "<< /Type /Page /Parent 3 0 R /MediaBox [0 0 200 200] >>"));
        assertThat(reader.pageCount(path)).isEqualTo(1);
    }
    @Test void 압축된_객체와_xref스트림의_정상_PDF도_읽는다() throws Exception {
        var path=dir.resolve("compressed.pdf");
        try(var output=Files.newOutputStream(path)) {
            var doc=new Document();var writer=PdfWriter.getInstance(doc,output);writer.setFullCompression();doc.open();
            doc.add(new Paragraph("Synthetic first page"));doc.newPage();doc.add(new Paragraph("Synthetic second page"));doc.close();
        }
        assertThat(reader.pageCount(path)).isEqualTo(2);
    }
    private byte[] pageTreePdf(String root,String... pages) throws Exception {
        var objects=new ArrayList<>(List.of("<< /Type /Catalog /Pages 2 0 R >>","<< /Type /Pages "+root+" >>"));
        objects.addAll(List.of(pages));
        var out=new ByteArrayOutputStream();out.write("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII));
        var offsets=new ArrayList<Integer>();
        for(int index=0;index<objects.size();index++) {
            offsets.add(out.size());out.write(((index+1)+" 0 obj\n"+objects.get(index)+"\nendobj\n").getBytes(StandardCharsets.US_ASCII));
        }
        int xref=out.size();
        out.write(("xref\n0 "+(objects.size()+1)+"\n0000000000 65535 f \n").getBytes(StandardCharsets.US_ASCII));
        for(int offset:offsets) out.write(String.format("%010d 00000 n \n",offset).getBytes(StandardCharsets.US_ASCII));
        out.write(("trailer\n<< /Size "+(objects.size()+1)+" /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF\n").getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }
}
