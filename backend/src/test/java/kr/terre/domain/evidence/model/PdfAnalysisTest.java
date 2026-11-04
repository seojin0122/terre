package kr.terre.domain.evidence.model;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PdfAnalysisTest {
    @Test void 처리단위_시도수는_이전_JSON과_생성자를_0으로_읽고_음수는_거부한다() {
        var json = new tools.jackson.databind.ObjectMapper();
        var legacy = json.readValue("{\"firstPage\":1,\"lastPage\":1,\"indicatorIds\":[1],\"status\":\"FAILED\",\"errorCode\":\"ANALYSIS_TIMEOUT\"}",
                PdfAnalysis.AnalysisUnit.class);
        assertThat(legacy.attempts()).isZero();
        assertThat(legacy).isEqualTo(new PdfAnalysis.AnalysisUnit(1,1,List.of(1L),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT"));
        var attempted = new PdfAnalysis.AnalysisUnit(1,1,List.of(1L),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT",3);
        assertThat(json.readValue(json.writeValueAsString(attempted),PdfAnalysis.AnalysisUnit.class)).isEqualTo(attempted);
        assertThatThrownBy(() -> new PdfAnalysis.AnalysisUnit(1,1,List.of(1L),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT",-1))
                .isInstanceOf(IllegalArgumentException.class);
    }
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
    @Test void 부분_완료는_실패_단위와_검증된_후보를_함께_보존한다() {
        var failed = new PdfAnalysis.AnalysisUnit(1, 1, List.of(1L), PdfAnalysis.UnitStatus.FAILED, "UNGROUNDED_CANDIDATE");
        var partial = new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL, "v6", 1,
                List.of(candidate(1)), List.of(), null, List.of(failed));
        assertThat(partial.candidates()).hasSize(1);
        assertThat(partial.units()).containsExactly(failed);
        assertThatThrownBy(() -> new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL, "v6", 1,
                List.of(candidate(1)), List.of(), null, List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void OCR_후보는_인용문과_정상_원문_좌표가_필요하다() {
        var valid = new PdfAnalysis.Candidate(1, 1, "OCR text", "OCR text", PdfAnalysis.StatementKind.DOCUMENTED,
                null, null, List.of(), PdfAnalysis.EvidenceType.OCR, List.of(), List.of(),
                List.of(List.of(0.1, 0.2, 0.3, 0.4)));
        assertThat(valid.evidenceType()).isEqualTo(PdfAnalysis.EvidenceType.OCR);
        assertThatThrownBy(() -> new PdfAnalysis.Candidate(1, 1, "OCR text", "OCR text", PdfAnalysis.StatementKind.DOCUMENTED,
                null, null, List.of(), PdfAnalysis.EvidenceType.OCR, List.of(), List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PdfAnalysis.Candidate(1, 1, "OCR text", "OCR text", PdfAnalysis.StatementKind.DOCUMENTED,
                null, null, List.of(), PdfAnalysis.EvidenceType.OCR, List.of(), List.of(),
                List.of(List.of(0.3, 0.2, 0.1, 0.4)))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void 범위는_숫자_표현을_통일하되_수치와_허용_정밀도는_그대로다() {
        for (String number : List.of("1.20", "0.0000", "1000.00", "12345678901234.12345678")) {
            var original = range(number);
            var normalized = range(new BigDecimal(number).stripTrailingZeros().toPlainString());
            assertThat(original).isEqualTo(normalized);
            assertThat(original.hashCode()).isEqualTo(normalized.hashCode());
            assertThat(original.lowerBound()).isEqualByComparingTo(number);
            assertThat(original.lowerBound().scale()).isNotNegative();
        }
        assertThat(range("1.20")).isNotEqualTo(range("1.21"));
        assertThatThrownBy(() -> range("1.200000000")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void 본문_범위_제안은_보존하되_OCR_대조_상태를_붙일_수_없다() {
        var review=range("1.20");
        var candidate=new PdfAnalysis.Candidate(1,1,"BOD 1.20 mg/L","BOD 1.20 mg/L",
                PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of(),PdfAnalysis.EvidenceType.TEXT,List.of(),List.of(review));
        assertThat(candidate.visualRanges()).containsExactly(review);
        var matched=new PdfAnalysis.VisualRange("BOD",new BigDecimal("1.20"),new BigDecimal("1.20"),"mg/L",
                "2024년",1,List.of(0.1,0.2,0.3,0.4),PdfAnalysis.RangeStatus.OCR_MATCHED);
        assertThatThrownBy(() -> new PdfAnalysis.Candidate(1,1,"BOD 1.20 mg/L","BOD 1.20 mg/L",
                PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of(),PdfAnalysis.EvidenceType.TEXT,List.of(),List.of(matched)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private PdfAnalysis.VisualRange range(String number) {
        return new PdfAnalysis.VisualRange("BOD",new BigDecimal(number),new BigDecimal(number),"mg/L",null,1,
                null,PdfAnalysis.RangeStatus.REVIEW_REQUIRED);
    }

    private PdfAnalysis.Candidate candidate(int page) {
        return new PdfAnalysis.Candidate(1,page,"original","original",PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of());
    }
}
