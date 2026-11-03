package kr.terre.domain.evidence.model;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** 회사 자료의 시점과 검토 전 작업 제안을 보존한다. 공시 충족·수행 승인과 별개다. */
public record CompanyEvidenceReview(long id,long orgId,Status status,Phase phase,String inputHash,
        Snapshot snapshot,List<DocumentResult> documents,List<Finding> findings,List<String> issues,
        String errorCode,int attempts,OffsetDateTime createdAt,OffsetDateTime updatedAt) {
    public enum Status { PROCESSING, SUCCEEDED, PARTIAL, FAILED }
    public enum Phase { DOCUMENTS, REVIEW, DONE }
    public enum DocumentKind { UPLOAD, PROJECT_DOCUMENT }
    public enum Assessment { SUPPORT_FOUND, PARTIAL, NOT_FOUND, EXPLICIT_GAP, EXPLAINED, UNCLEAR }
    public enum TaskKind { VERIFY_EVIDENCE, REQUEST_DOCUMENT, COMPLETE_PERIOD, CONFIRM_SCOPE,
        CONFIRM_IMPLEMENTATION, MEASUREMENT_PLAN, UPDATE_ANALYSIS, REVIEW_EXPLANATION }
    public enum Priority { HIGH, MEDIUM, LOW }
    public record History(long id,long orgId,Status status,Phase phase,Criteria criteria,String analyzerVersion,
            int attempts,String errorCode,OffsetDateTime createdAt,OffsetDateTime updatedAt) {}
    public record Criteria(LocalDate periodStart,LocalDate periodEnd) {
        public Criteria {
            if(periodStart==null || periodEnd==null || periodStart.isAfter(periodEnd))
                throw new IllegalArgumentException("검토할 기간의 시작일과 종료일을 확인해 주세요.");
        }
    }
    public record Site(long id,String name,long revision) {}
    public record Target(PdfAnalysis.Definition indicator,String evidenceRule) {}
    public record Document(long id,DocumentKind kind,String fileName,String fingerprint) {
        public String ref() { return kind.name()+":"+id; }
    }
    public record Source(String ref,String kind,String content,boolean current,String verification,
            Long siteId,String state,Long indicatorId,boolean direct) {}
    public record Snapshot(Criteria criteria,List<Target> targets,List<Site> sites,List<Document> documents,
            List<Source> sources,String analyzerVersion) {}
    public record Captured(Snapshot snapshot,String fingerprint) {}
    public record DocumentResult(String ref,String status,Long analysisId,List<PdfAnalysis.Candidate> candidates,
            List<PdfAnalysis.Definition> indicators,String errorCode) {}
    public record ReviewItem(PdfAnalysis.Definition indicator,String evidenceRule,Long siteId,String siteName,List<Source> sources) {}
    public record Request(String periodStart,String periodEnd,List<ReviewItem> items,boolean coverageComplete) {}
    public record SuggestedTask(TaskKind kind,String title,String description,Priority priority) {}
    public record Finding(long indicatorId,Long siteId,Assessment assessment,String summary,
            List<String> missingFacts,List<String> sourceRefs,SuggestedTask task) {}
    public record Result(List<Finding> items,String errorCode) {}
}
