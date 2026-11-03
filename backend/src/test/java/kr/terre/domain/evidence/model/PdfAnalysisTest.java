package kr.terre.domain.evidence.model;

import static org.assertj.core.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class PdfAnalysisTest {
    @Test void 후보가_없는_성공은_거부한다() {
        assertThatThrownBy(() -> new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,"v1",1,List.of(),List.of(),null))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void 실패_응답에_후보를_숨겨_담지_않는다() {
        assertThatThrownBy(() -> new PdfAnalysis.Result(PdfAnalysis.Status.FAILED,"v1",1,List.of(candidate(1)),List.of(),"FAILED"))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void 없는_페이지와_빈_인용문을_거부한다() {
        assertThatThrownBy(() -> new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,"v1",1,List.of(candidate(2)),List.of(),null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PdfAnalysis.Candidate(1,1,"","value",PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void 자료없음과_근거없음은_구분된다() {
        for (var state : List.of(PdfAnalysis.Status.NO_TEXT,PdfAnalysis.Status.NO_EVIDENCE)) {
            assertThat(new PdfAnalysis.Result(state,"v1",1,List.of(),List.of(),null).status()).isEqualTo(state);
        }
    }
    private PdfAnalysis.Candidate candidate(int page) {
        return new PdfAnalysis.Candidate(1,page,"original","original",PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of());
    }
}
