package kr.terre.domain.evidence.infrastructure;

import static org.assertj.core.api.Assertions.*;
import com.lowagie.text.Document;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
}
