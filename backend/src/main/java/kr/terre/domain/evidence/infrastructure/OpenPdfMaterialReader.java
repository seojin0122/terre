package kr.terre.domain.evidence.infrastructure;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.RandomAccessFileOrArray;
import java.nio.file.Path;
import kr.terre.domain.evidence.model.MaterialPdfReader;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.springframework.stereotype.Component;

@Component
class OpenPdfMaterialReader implements MaterialPdfReader {
    @Override
    public int pageCount(Path path) {
        try (var input = new RandomAccessFileOrArray(path.toString(), false, true)) {
            // 전체 파일을 메모리에 복사하지 않고 원본의 쪽 수만 확인한다.
            PdfReader reader = new PdfReader(input, null);
            try {
                if (reader.isEncrypted() || reader.getNumberOfPages() < 1)
                    throw new CustomException(ErrorCode.INVALID_REQUEST, "암호 없는 정상 PDF를 올려 주세요.");
                return reader.getNumberOfPages();
            } finally { reader.close(); }
        } catch (CustomException e) { throw e; }
        catch (NoClassDefFoundError e) {
            if(e.getMessage()!=null && (e.getMessage().startsWith("org/bouncycastle/")
                    || e.getMessage().equals("Could not initialize class com.lowagie.text.pdf.PdfEncryption")))
                throw new CustomException(ErrorCode.INVALID_REQUEST,"암호화된 PDF는 등록할 수 없습니다.");
            throw e;
        }
        catch (Exception e) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "PDF의 원본 쪽을 확인하지 못했습니다.");
        }
    }
}
