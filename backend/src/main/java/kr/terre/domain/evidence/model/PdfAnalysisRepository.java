package kr.terre.domain.evidence.model;

import java.util.List;
import java.util.Optional;

public interface PdfAnalysisRepository {
    record Claim(PdfAnalysis analysis, String token, boolean acquired) {}
    Claim claim(long uploadId, long orgId, long memberId, String requestHash, String fileHash,
            String extractor, List<PdfAnalysis.Definition> indicators);
    default Claim claim(long uploadId, long orgId, long memberId, String requestHash, String fileHash,
            String extractor, List<PdfAnalysis.Definition> indicators, boolean retry) {
        return claim(uploadId, orgId, memberId, requestHash, fileHash, extractor, indicators);
    }
    boolean complete(long id, String token, PdfAnalysis.Result result);
    PdfAnalysis.RangeEvidence registerRanges(PdfAnalysis analysis, PdfAnalysis.Candidate candidate, Long siteId,
            String valueText, PdfAnalysis.RangeDetails details);
    Optional<PdfAnalysis.RangeEvidence> findRangeEvidence(long orgId, long analysisId, int ordinal, Long siteId);
    Optional<PdfAnalysis> find(long id);
    List<PdfAnalysis> findByUpload(long uploadId);
}
