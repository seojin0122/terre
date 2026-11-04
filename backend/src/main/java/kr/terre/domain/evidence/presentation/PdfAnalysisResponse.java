package kr.terre.domain.evidence.presentation;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kr.terre.domain.evidence.model.PdfAnalysis;

/** 현재 후보와 실행 당시 항목 정의·원문 위치를 함께 반환한다. */
public record PdfAnalysisResponse(long id, long uploadId, String status, String extractor, int pageCount,
        String errorCode, List<String> warnings, List<CandidateResponse> candidates,
        List<DefinitionResponse> indicators, String fileSha256, int attempts,
        OffsetDateTime createdAt, OffsetDateTime updatedAt, List<AnalysisUnitResponse> units) {
    public record DefinitionResponse(long id, String framework, String code, String name, String requirements,
            String inputType, boolean siteScoped) {}
    public record MeasurementResponse(String sourceQuote, String metric, String value, String unit, String period, String scope,
            String kind, String aggregation) {}
    public record CandidateResponse(int ordinal, long indicatorId, int page, String quote, String valueText,
            String statementKind, String period, String scope, List<MeasurementResponse> measurements,
            String verification, boolean requiresInputReview, String evidenceType, List<VisualResponse> visualEvidence,
            List<VisualRangeResponse> visualRanges, List<List<Double>> ocrRegions) {}
    public record VisualResponse(int page,String observation,String transcribedText,String previewUrl,String verification) {}
    public record VisualRangeResponse(String metric, BigDecimal lowerBound, BigDecimal upperBound, String unit,
            String period, int page, List<Double> region, String status) {}
    public record AnalysisUnitResponse(int firstPage, int lastPage, List<Long> indicatorIds,
            String status, String errorCode, int attempts) {}

    public static PdfAnalysisResponse from(PdfAnalysis a) {
        var candidates = java.util.stream.IntStream.range(0, a.candidates().size())
                .mapToObj(index -> candidate(a.candidates().get(index),index,p -> "/api/v1/screenings/"+a.id()+"/pages/"+p)).toList();
        return new PdfAnalysisResponse(a.id(), a.uploadId(), a.status().name(), a.extractor(), a.pageCount(),
                a.errorCode(), a.warnings(), candidates, a.indicators().stream().map(PdfAnalysisResponse::definition).toList(),
                a.fileSha256(), a.attempts(), a.createdAt(), a.updatedAt(),
                a.units().stream().map(u -> new AnalysisUnitResponse(u.firstPage(), u.lastPage(), u.indicatorIds(),
                        u.status().name(), u.errorCode(), u.attempts())).toList());
    }
    public static DefinitionResponse definition(PdfAnalysis.Definition d) {
        return new DefinitionResponse(d.id(),d.framework(),d.code(),d.name(),d.requirements(),d.inputType(),d.siteScoped());
    }
    public static CandidateResponse candidate(PdfAnalysis.Candidate c,int index,java.util.function.IntFunction<String> preview) {
        return new CandidateResponse(index, c.indicatorId(), c.page(), c.quote(), c.valueText(),
                    c.statementKind().name(), c.period(), c.scope(), c.measurements().stream().map(m ->
                    new MeasurementResponse(m.sourceQuote(), m.metric(), m.value(), m.unit(), m.period(), m.scope(),
                            m.kind().name(), m.aggregation())).toList(), "PREDICTED", true,c.evidenceType().name(),
                    c.visualEvidence().stream().map(v -> new VisualResponse(v.page(),v.observation(),v.transcribedText(),
                            preview.apply(v.page()),"VISUAL_UNVERIFIED")).toList(),
                    c.visualRanges().stream().map(PdfAnalysisResponse::range).toList(), c.ocrRegions());
    }
    public static VisualRangeResponse range(PdfAnalysis.VisualRange r) {
        return new VisualRangeResponse(r.metric(), r.lowerBound(), r.upperBound(), r.unit(), r.period(),
                r.page(), r.region(), r.status().name());
    }
}
