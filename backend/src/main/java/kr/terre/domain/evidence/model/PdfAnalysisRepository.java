package kr.terre.domain.evidence.model;

import java.util.List;
import java.util.Optional;

public interface PdfAnalysisRepository {
    record Claim(PdfAnalysis analysis, String token, boolean acquired) {}
    Claim claim(long uploadId, long orgId, long memberId, String requestHash, String fileHash,
            String extractor, List<PdfAnalysis.Definition> indicators);
    boolean complete(long id, String token, PdfAnalysis.Result result);
    Optional<PdfAnalysis> find(long id);
    List<PdfAnalysis> findByUpload(long uploadId);
}
