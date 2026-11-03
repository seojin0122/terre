package kr.terre.domain.evidence.model;

import java.time.OffsetDateTime;
import java.util.List;

/** 추출 후보는 확정 근거와 분리한다. 페이지·수치·항목 정의를 실행 당시 값으로 보존한다. */
public record PdfAnalysis(long id, long uploadId, long orgId, Status status, String extractor,
        int pageCount, String errorCode, List<String> warnings, List<Candidate> candidates,
        List<Definition> indicators, String fileSha256, int attempts,
        OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    public enum Status { PROCESSING, SUCCEEDED, NO_EVIDENCE, NO_TEXT, UNSUPPORTED, INVALID_FILE, FAILED }
    public enum StatementKind { DOCUMENTED, NEGATIVE, PLANNED, NOT_MEASURED, UNCLEAR }
    public enum MeasurementKind { ACTUAL, BASELINE, TARGET, PLANNED, NOT_MEASURED, UNKNOWN }
    public enum EvidenceType { TEXT, IMAGE, MIXED }
    public record VisualEvidence(int page, String observation, String transcribedText) {}

    public record Definition(long id, String framework, String code, String name, String requirements,
            String inputType, boolean siteScoped) {}
    public record Measurement(String sourceQuote, String metric, String value, String unit, String period, String scope,
            MeasurementKind kind, String aggregation) {}
    public record Candidate(long indicatorId, int page, String quote, String valueText, StatementKind statementKind,
            String period, String scope, List<Measurement> measurements, EvidenceType evidenceType,
            List<VisualEvidence> visualEvidence) {
        public Candidate(long indicatorId, int page, String quote, String valueText, StatementKind statementKind,
                String period, String scope, List<Measurement> measurements) {
            this(indicatorId,page,quote,valueText,statementKind,period,scope,measurements,EvidenceType.TEXT,List.of());
        }
        public Candidate {
            evidenceType = evidenceType == null ? EvidenceType.TEXT : evidenceType;
            visualEvidence = visualEvidence == null ? List.of() : List.copyOf(visualEvidence);
            measurements = List.copyOf(measurements);
            if (indicatorId <= 0 || page <= 0 || quote == null || (evidenceType != EvidenceType.IMAGE && quote.isBlank())
                    || valueText == null || valueText.isBlank() || statementKind == null) {
                throw new IllegalArgumentException("원문 위치와 후보 내용을 확인해 주세요.");
            }
            if (evidenceType == EvidenceType.TEXT && !visualEvidence.isEmpty()
                    || evidenceType != EvidenceType.TEXT && visualEvidence.isEmpty()
                    || visualEvidence.stream().anyMatch(v -> v.page()!=page || v.observation()==null || v.observation().isBlank())
                    || evidenceType == EvidenceType.IMAGE && (!quote.isEmpty() || !measurements.isEmpty() || statementKind != StatementKind.UNCLEAR)) {
                throw new IllegalArgumentException("사진 해석과 원문 인용을 구분해 주세요.");
            }
        }
    }
    public record Result(Status status, String extractor, int pageCount, List<Candidate> candidates,
            List<String> warnings, String errorCode) {
        public Result {
            candidates = List.copyOf(candidates);
            warnings = List.copyOf(warnings);
            if (status == null || status == Status.PROCESSING || pageCount < 0 || extractor == null
                    || (status == Status.SUCCEEDED) != !candidates.isEmpty()
                    || candidates.stream().anyMatch(c -> c.page() > pageCount)) {
                throw new IllegalArgumentException("분석 결과의 상태와 후보가 맞지 않습니다.");
            }
        }
    }
}
