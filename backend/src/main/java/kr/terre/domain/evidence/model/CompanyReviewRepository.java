package kr.terre.domain.evidence.model;

import java.util.List;
import java.util.Optional;

public interface CompanyReviewRepository {
    record Claim(CompanyEvidenceReview review,String token,boolean acquired) {}
    Claim claim(long orgId,long memberId,CompanyEvidenceReview.Captured input,boolean retry);
    boolean checkpoint(long id,String token,CompanyEvidenceReview.Phase phase,
            List<CompanyEvidenceReview.DocumentResult> documents,List<CompanyEvidenceReview.Finding> findings,List<String> issues);
    void finish(long id,String token,CompanyEvidenceReview.Status status,String errorCode);
    Optional<CompanyEvidenceReview> find(long id);
    List<CompanyEvidenceReview.History> list(long orgId);
}
