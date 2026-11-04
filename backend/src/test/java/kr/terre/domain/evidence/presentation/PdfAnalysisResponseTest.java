package kr.terre.domain.evidence.presentation;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kr.terre.domain.evidence.model.PdfAnalysis;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class PdfAnalysisResponseTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void 분석_DTO는_범위_숫자_정밀도와_null_상태_문자열_및_0회_시도를_그대로_반환한다() {
        var range = range();
        var candidate = new PdfAnalysis.Candidate(31,1,"BOD range","BOD range",PdfAnalysis.StatementKind.PLANNED,
                null,null,List.of(),PdfAnalysis.EvidenceType.OCR,List.of(),List.of(range),List.of(List.of(0.1,0.2,0.3,0.4)));
        var unit = new PdfAnalysis.AnalysisUnit(1,1,List.of(31L),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT");
        var time = OffsetDateTime.parse("2026-11-04T10:00:00+09:00");
        var analysis = new PdfAnalysis(1,2,3,PdfAnalysis.Status.PARTIAL,"version",1,"ANALYSIS_TIMEOUT",List.of(),
                List.of(candidate),List.of(),"a".repeat(64),2,time,time,List.of(unit));

        String body = json.writeValueAsString(PdfAnalysisResponse.from(analysis));
        var tree = json.readTree(body);
        var dto = json.readValue(body,PdfAnalysisResponse.class);
        assertThat(dto.candidates().get(0).visualRanges().get(0).upperBound()).isEqualByComparingTo("12345678901234.12345678");
        assertThat(body).contains("\"upperBound\":12345678901234.12345678");
        assertThat(tree.at("/candidates/0/visualRanges/0/upperBound").isNumber()).isTrue();
        assertThat(tree.at("/candidates/0/visualRanges/0/status").asString()).isEqualTo("OCR_MATCHED");
        assertThat(tree.at("/candidates/0/statementKind").asString()).isEqualTo("PLANNED");
        assertThat(tree.at("/candidates/0/period").isNull()).isTrue();
        assertThat(tree.at("/candidates/0/scope").isNull()).isTrue();
        assertThat(tree.at("/candidates/0/verification").asString()).isEqualTo("PREDICTED");
        assertThat(tree.at("/units/0")).isEqualTo(json.readTree("""
                {"firstPage":1,"lastPage":1,"indicatorIds":[31],"status":"FAILED","errorCode":"ANALYSIS_TIMEOUT","attempts":0}
                """));
        assertThat(dto.createdAt()).isEqualTo(time);
    }

    @Test void 범위_승인_DTO는_등록_식별자와_원래_계획_인용_기간_대상을_유지한다() {
        var details = new PdfAnalysis.RangeDetails(7,2,9,List.of(range()),PdfAnalysis.StatementKind.PLANNED,
                "시설A 측정 계획 원문","2024년","시설A");
        var time = OffsetDateTime.parse("2026-11-04T10:00:00+09:00");
        var evidence = new PdfAnalysis.RangeEvidence(11,12,31,null,"등록된 범위",time,details);
        var dto = RangeEvidenceResponse.from(evidence);
        String body = json.writeValueAsString(dto);
        var tree = json.readTree(body);
        var reread = json.readValue(body,RangeEvidenceResponse.class);
        assertThat(reread).usingRecursiveComparison().ignoringFields("reviewedAt").isEqualTo(dto);
        assertThat(reread.reviewedAt().toInstant()).isEqualTo(time.toInstant());
        assertThat(tree.get("id").asLong()).isEqualTo(11);
        assertThat(tree.get("uploadId").asLong()).isEqualTo(12);
        assertThat(tree.get("indicatorId").asLong()).isEqualTo(31);
        assertThat(tree.get("siteId").isNull()).isTrue();
        assertThat(tree.at("/details/analysisId").asLong()).isEqualTo(7);
        assertThat(tree.at("/details/ordinal").asInt()).isEqualTo(2);
        assertThat(tree.at("/details/reviewedBy").asLong()).isEqualTo(9);
        assertThat(tree.at("/details/statementKind").asString()).isEqualTo("PLANNED");
        assertThat(tree.at("/details/quote").asString()).isEqualTo("시설A 측정 계획 원문");
        assertThat(tree.at("/details/period").asString()).isEqualTo("2024년");
        assertThat(tree.at("/details/scope").asString()).isEqualTo("시설A");
        assertThat(reread.details().ranges().get(0).upperBound()).isEqualByComparingTo("12345678901234.12345678");
        assertThat(tree.at("/details/ranges/0/status").asString()).isEqualTo("OCR_MATCHED");
    }

    @Test void 과거_승인_상세의_추가필드_누락은_확정_실적으로_채우지_않고_null을_반환한다() {
        var historical = new PdfAnalysis.RangeDetails(7,2,9,List.of(range()));
        var response = RangeEvidenceResponse.from(new PdfAnalysis.RangeEvidence(11,12,31,null,"원문",null,historical));
        var details = json.readTree(json.writeValueAsString(response)).get("details");
        assertThat(details.get("statementKind").asString()).isEqualTo("UNCLEAR");
        for (String field : List.of("quote","period","scope")) {
            assertThat(details.has(field)).isTrue();
            assertThat(details.get(field).isNull()).isTrue();
        }
        assertThat(details.get("ranges").size()).isEqualTo(1);
    }

    private PdfAnalysis.VisualRange range() {
        return new PdfAnalysis.VisualRange("BOD",new BigDecimal("1.20"),new BigDecimal("12345678901234.12345678"),
                "mg/L","2024년",1,List.of(0.1,0.2,0.3,0.4),PdfAnalysis.RangeStatus.OCR_MATCHED);
    }
}
