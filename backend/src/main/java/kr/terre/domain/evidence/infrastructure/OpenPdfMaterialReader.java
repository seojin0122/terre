package kr.terre.domain.evidence.infrastructure;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.RandomAccessFileOrArray;
import com.lowagie.text.pdf.PdfDictionary;
import com.lowagie.text.pdf.PdfIndirectReference;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfObject;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashSet;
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
                return verifiedPageCount(reader);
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

    private record PageNode(PdfObject reference,Integer expectedCount,int startCount) {}

    private static int verifiedPageCount(PdfReader reader) {
        var pending=new ArrayDeque<PageNode>();
        var visited=new HashSet<Integer>();
        pending.push(new PageNode(reader.getCatalog().get(PdfName.PAGES),null,0));
        int pages=0;
        while(!pending.isEmpty()) {
            var node=pending.pop();
            if(node.expectedCount()!=null) {
                if(pages-node.startCount()!=node.expectedCount()) throw invalidPages();
                continue;
            }
            // 쪽 수 선언만 믿으면 빈 페이지 트리·순환 참조를 정상 원본으로 등록할 수 있다.
            if(!(node.reference() instanceof PdfIndirectReference ref) || !visited.add(ref.getNumber())
                    || !(PdfReader.getPdfObjectRelease(ref) instanceof PdfDictionary dictionary)) throw invalidPages();
            var type=dictionary.getAsName(PdfName.TYPE);
            if(PdfName.PAGE.equals(type)) { pages++; continue; }
            if(!PdfName.PAGES.equals(type)) throw invalidPages();
            var kids=dictionary.getAsArray(PdfName.KIDS);
            var count=dictionary.getAsNumber(PdfName.COUNT);
            if(kids==null || kids.isEmpty() || count==null) throw invalidPages();
            int expected=new BigDecimal(count.toString()).intValueExact();
            if(expected<1 || expected>=reader.getXrefSize()) throw invalidPages();
            pending.push(new PageNode(null,expected,pages));
            for(int index=kids.size()-1;index>=0;index--) pending.push(new PageNode(kids.getPdfObject(index),null,0));
        }
        if(pages<1 || pages!=reader.getNumberOfPages()) throw invalidPages();
        return pages;
    }

    private static CustomException invalidPages() {
        return new CustomException(ErrorCode.INVALID_REQUEST,"PDF의 실제 페이지 구조와 쪽 수를 확인해 주세요.");
    }
}
