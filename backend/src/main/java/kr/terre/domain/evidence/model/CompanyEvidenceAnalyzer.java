package kr.terre.domain.evidence.model;

public interface CompanyEvidenceAnalyzer {
    CompanyEvidenceReview.Result review(CompanyEvidenceReview.Request request);
}
