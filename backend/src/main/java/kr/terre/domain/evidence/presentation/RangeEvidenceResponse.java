package kr.terre.domain.evidence.presentation;

import java.time.OffsetDateTime;
import java.util.List;
import kr.terre.domain.evidence.model.PdfAnalysis;

/** 범위 원문을 확인한 이력과 원래 문서의 사실 종류를 응답 DTO로 전달한다. */
public record RangeEvidenceResponse(long id, long uploadId, long indicatorId, Long siteId, String valueText,
        OffsetDateTime reviewedAt, RangeDetailsResponse details) {
    public record RangeDetailsResponse(long analysisId, int ordinal, long reviewedBy,
            List<PdfAnalysisResponse.VisualRangeResponse> ranges, String statementKind,
            String quote, String period, String scope) {}

    public static RangeEvidenceResponse from(PdfAnalysis.RangeEvidence evidence) {
        var details = evidence.details();
        return new RangeEvidenceResponse(evidence.id(), evidence.uploadId(), evidence.indicatorId(),
                evidence.siteId(), evidence.valueText(), evidence.reviewedAt(), details == null ? null :
                new RangeDetailsResponse(details.analysisId(), details.ordinal(), details.reviewedBy(),
                        details.ranges().stream().map(PdfAnalysisResponse::range).toList(),
                        details.statementKind().name(), details.quote(), details.period(), details.scope()));
    }
}
