package kr.terre.domain.evidence.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

/** 추출 후보는 확정 근거와 분리한다. 페이지·수치·항목 정의를 실행 당시 값으로 보존한다. */
public record PdfAnalysis(long id, long uploadId, long orgId, Status status, String extractor,
        int pageCount, String errorCode, List<String> warnings, List<Candidate> candidates,
        List<Definition> indicators, String fileSha256, int attempts,
        OffsetDateTime createdAt, OffsetDateTime updatedAt, List<AnalysisUnit> units) {
    public PdfAnalysis {
        units = units == null ? List.of() : List.copyOf(units);
    }
    public static boolean sourceError(String code) {
        return code != null && Set.of("EMPTY_FILE", "INVALID_PDF", "ENCRYPTED_PDF", "UNSUPPORTED_FILE",
                "DOCUMENT_LIMIT", "VISUAL_DOCUMENT_LIMIT", "VISUAL_PAGE_COUNT_MISMATCH", "UNAPPLIED_REDACTION", "FILE_UNAVAILABLE", "VISUAL_RENDER_FAILED")
                .contains(code);
    }

    public static final int MAX_PAGE_COUNT = 500;
    public enum Status { PROCESSING, SUCCEEDED, PARTIAL, NO_EVIDENCE, NO_TEXT, UNSUPPORTED, INVALID_FILE, FAILED }
    public enum StatementKind { DOCUMENTED, NEGATIVE, PLANNED, NOT_MEASURED, UNCLEAR }
    public enum MeasurementKind { ACTUAL, BASELINE, TARGET, PLANNED, NOT_MEASURED, UNKNOWN }
    public enum EvidenceType { TEXT, OCR, IMAGE, MIXED }
    public enum UnitStatus { SUCCEEDED, NO_EVIDENCE, FAILED }
    public record AnalysisUnit(int firstPage, int lastPage, List<Long> indicatorIds, UnitStatus status, String errorCode, int attempts) {
        public AnalysisUnit(int firstPage, int lastPage, List<Long> indicatorIds, UnitStatus status, String errorCode) {
            this(firstPage, lastPage, indicatorIds, status, errorCode, 0);
        }
        @com.fasterxml.jackson.annotation.JsonCreator
        public static AnalysisUnit fromJson(@com.fasterxml.jackson.annotation.JsonProperty("firstPage") int firstPage,
                @com.fasterxml.jackson.annotation.JsonProperty("lastPage") int lastPage,
                @com.fasterxml.jackson.annotation.JsonProperty("indicatorIds") List<Long> indicatorIds,
                @com.fasterxml.jackson.annotation.JsonProperty("status") UnitStatus status,
                @com.fasterxml.jackson.annotation.JsonProperty("errorCode") String errorCode,
                @com.fasterxml.jackson.annotation.JsonProperty("attempts") Integer attempts) {
            return new AnalysisUnit(firstPage, lastPage, indicatorIds, status, errorCode, attempts == null ? 0 : attempts);
        }
        public AnalysisUnit {
            indicatorIds = List.copyOf(indicatorIds);
            if (firstPage < 1 || lastPage < firstPage || lastPage > MAX_PAGE_COUNT
                    || indicatorIds.isEmpty() || indicatorIds.size() > 100
                    || indicatorIds.stream().anyMatch(id -> id == null || id <= 0)
                    || indicatorIds.stream().distinct().count() != indicatorIds.size()
                    || attempts < 0 || status == null || (status == UnitStatus.FAILED) != (errorCode != null)
                    || errorCode != null && (errorCode.isBlank() || errorCode.length() > 80)) {
                throw new IllegalArgumentException("분석 단위의 페이지와 상태를 확인해 주세요.");
            }
        }
    }
    public record Resume(List<Candidate> candidates, List<AnalysisUnit> units) {
        public Resume {
            candidates = List.copyOf(candidates);
            units = List.copyOf(units);
        }
    }
    public record VisualEvidence(int page, String observation, String transcribedText) {}

    public enum RangeStatus { OCR_MATCHED, REVIEW_REQUIRED }
    public record VisualRange(String metric, BigDecimal lowerBound, BigDecimal upperBound, String unit,
            String period, int page, List<Double> region, RangeStatus status) {
        public VisualRange {
            region = region == null ? null : List.copyOf(region);
            if (metric == null || metric.isBlank() || metric.length() > 200 || unit == null || unit.isBlank()
                    || unit.length() > 80 || lowerBound == null || upperBound == null
                    || lowerBound.compareTo(upperBound) > 0 || lowerBound.precision() > 22 || upperBound.precision() > 22
                    || lowerBound.scale() < 0 || lowerBound.scale() > 8 || upperBound.scale() < 0 || upperBound.scale() > 8
                    || page <= 0 || status == null || period != null && (period.isBlank() || period.length() > 200)
                    || (status == RangeStatus.OCR_MATCHED) != (region != null)
                    || region != null && (period == null || region.size() != 4
                        || region.stream().anyMatch(n -> !Double.isFinite(n) || n < 0 || n > 1)
                        || region.get(0) >= region.get(2) || region.get(1) >= region.get(3))) {
                throw new IllegalArgumentException("측정 범위와 원문 위치를 확인해 주세요.");
            }
            // JSON 왕복의 소수점 표현 차이가 같은 수치의 재시도를 막지 않게 한다.
            lowerBound = lowerBound.stripTrailingZeros();
            upperBound = upperBound.stripTrailingZeros();
            if (lowerBound.scale() < 0) lowerBound = lowerBound.setScale(0);
            if (upperBound.scale() < 0) upperBound = upperBound.setScale(0);
        }
    }

    public record RangeDetails(long analysisId, int ordinal, long reviewedBy, List<VisualRange> ranges) {}
    public record RangeEvidence(long id, long uploadId, long indicatorId, Long siteId, String valueText,
            OffsetDateTime reviewedAt, RangeDetails details) {}

    public record Definition(long id, String framework, String code, String name, String requirements,
            String inputType, boolean siteScoped) {}
    public record Measurement(String sourceQuote, String metric, String value, String unit, String period, String scope,
            MeasurementKind kind, String aggregation) {}
    public record Candidate(long indicatorId, int page, String quote, String valueText, StatementKind statementKind,
            String period, String scope, List<Measurement> measurements, EvidenceType evidenceType,
            List<VisualEvidence> visualEvidence, List<VisualRange> visualRanges, List<List<Double>> ocrRegions) {
        public Candidate(long indicatorId, int page, String quote, String valueText, StatementKind statementKind,
                String period, String scope, List<Measurement> measurements, EvidenceType evidenceType,
                List<VisualEvidence> visualEvidence, List<VisualRange> visualRanges) {
            this(indicatorId,page,quote,valueText,statementKind,period,scope,measurements,evidenceType,visualEvidence,visualRanges,List.of());
        }
        public Candidate(long indicatorId, int page, String quote, String valueText, StatementKind statementKind,
                String period, String scope, List<Measurement> measurements, EvidenceType evidenceType,
                List<VisualEvidence> visualEvidence) {
            this(indicatorId,page,quote,valueText,statementKind,period,scope,measurements,evidenceType,visualEvidence,List.of());
        }
        public Candidate(long indicatorId, int page, String quote, String valueText, StatementKind statementKind,
                String period, String scope, List<Measurement> measurements) {
            this(indicatorId,page,quote,valueText,statementKind,period,scope,measurements,EvidenceType.TEXT,List.of());
        }
        public Candidate {
            evidenceType = evidenceType == null ? EvidenceType.TEXT : evidenceType;
            visualEvidence = visualEvidence == null ? List.of() : List.copyOf(visualEvidence);
            measurements = List.copyOf(measurements);
            visualRanges = visualRanges == null ? List.of() : List.copyOf(visualRanges);
            ocrRegions = ocrRegions == null ? List.of() : ocrRegions.stream().map(List::copyOf).toList();
            if ((evidenceType == EvidenceType.OCR) != !ocrRegions.isEmpty()
                    || ocrRegions.stream().anyMatch(r -> r.size() != 4
                        || r.stream().anyMatch(n -> !Double.isFinite(n) || n < 0 || n > 1)
                        || r.get(0) >= r.get(2) || r.get(1) >= r.get(3))) {
                throw new IllegalArgumentException("OCR 원문 위치를 확인해 주세요.");
            }
            if (visualRanges.size() > 50 || visualRanges.stream().anyMatch(r -> r.page() != page)
                    || visualEvidence.isEmpty() && evidenceType != EvidenceType.OCR
                        && visualRanges.stream().anyMatch(r -> r.status() == RangeStatus.OCR_MATCHED)) {
                throw new IllegalArgumentException("측정 범위가 후보의 원문 페이지와 맞지 않습니다.");
            }
            if (indicatorId <= 0 || page <= 0 || quote == null || (evidenceType != EvidenceType.IMAGE && quote.isBlank())
                    || valueText == null || valueText.isBlank() || statementKind == null) {
                throw new IllegalArgumentException("원문 위치와 후보 내용을 확인해 주세요.");
            }
            if (evidenceType == EvidenceType.TEXT && !visualEvidence.isEmpty()
                    || (evidenceType == EvidenceType.IMAGE || evidenceType == EvidenceType.MIXED) && visualEvidence.isEmpty()
                    || visualEvidence.stream().anyMatch(v -> v.page()!=page || v.observation()==null || v.observation().isBlank())
                    || evidenceType == EvidenceType.IMAGE && (!quote.isEmpty() || !measurements.isEmpty() || statementKind != StatementKind.UNCLEAR)) {
                throw new IllegalArgumentException("사진 해석과 원문 인용을 구분해 주세요.");
            }
        }
    }
    public record Result(Status status, String extractor, int pageCount, List<Candidate> candidates,
            List<String> warnings, String errorCode, List<AnalysisUnit> units) {
        public Result(Status status, String extractor, int pageCount, List<Candidate> candidates,
                List<String> warnings, String errorCode) {
            this(status, extractor, pageCount, candidates, warnings, errorCode, List.of());
        }
        public Result {
            candidates = List.copyOf(candidates);
            warnings = List.copyOf(warnings);
            units = units == null ? List.of() : List.copyOf(units);
            if (status == null || status == Status.PROCESSING || pageCount < 0 || pageCount > MAX_PAGE_COUNT || extractor == null
                    || status == Status.SUCCEEDED && candidates.isEmpty()
                    || status != Status.SUCCEEDED && status != Status.PARTIAL && !candidates.isEmpty()
                    || status == Status.PARTIAL && units.stream().noneMatch(u -> u.status() == UnitStatus.FAILED)
                    || (status == Status.SUCCEEDED || status == Status.NO_EVIDENCE)
                        && units.stream().anyMatch(u -> u.status() == UnitStatus.FAILED)
                    || candidates.stream().anyMatch(c -> c.page() > pageCount)
                    || units.stream().anyMatch(u -> u.lastPage() > pageCount)) {
                throw new IllegalArgumentException("분석 결과의 상태와 후보가 맞지 않습니다.");
            }
        }
    }
}
