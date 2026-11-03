package kr.terre.domain.evidence.presentation;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.IntStream;
import kr.terre.domain.evidence.application.CompanyReviewService;
import kr.terre.domain.evidence.model.CompanyEvidenceReview;

/** 화면에 필요한 검토 시점·출처·제안만 반환하며 저장소 경로는 노출하지 않는다. */
public record CompanyReviewResponse(long id,long orgId,String status,String phase,String analyzerVersion,
        LocalDate periodStart,LocalDate periodEnd,Boolean sourceChanged,boolean coverageComplete,
        boolean requiresHumanReview,int attempts,String errorCode,List<String> issues,
        List<Target> targets,List<Site> sites,List<Document> documents,List<Source> sources,
        List<DocumentResult> documentResults,List<Finding> findings,OffsetDateTime createdAt,OffsetDateTime updatedAt) {
    public record Target(PdfAnalysisResponse.DefinitionResponse indicator,String evidenceRule) {}
    public record Site(long id,String name,long revision) {}
    public record Document(String ref,long id,String kind,String fileName,String fingerprint,String previewBaseUrl) {}
    public record Source(String ref,String kind,String content,boolean current,String verification,Long siteId,String state,Long indicatorId) {}
    public record DocumentResult(String ref,String status,Long analysisId,String errorCode,List<PdfAnalysisResponse.CandidateResponse> candidates) {}
    public record Task(String kind,String title,String description,String priority,boolean suggested) {}
    public record Finding(long indicatorId,Long siteId,String assessment,String summary,List<String> missingFacts,List<String> sourceRefs,Task task) {}
    public record HistoryResponse(long id,long orgId,String status,String phase,LocalDate periodStart,LocalDate periodEnd,
            String analyzerVersion,int attempts,String errorCode,OffsetDateTime createdAt,OffsetDateTime updatedAt) {
        static HistoryResponse from(CompanyEvidenceReview.History h) {
            return new HistoryResponse(h.id(),h.orgId(),h.status().name(),h.phase().name(),h.criteria().periodStart(),
                    h.criteria().periodEnd(),h.analyzerVersion(),h.attempts(),h.errorCode(),h.createdAt(),h.updatedAt());
        }
    }

    public static CompanyReviewResponse from(CompanyReviewService.View view) {
        var r=view.review();var s=r.snapshot();
        var sourceCatalog=kr.terre.domain.evidence.model.CompanyReviewRules.sources(s,r.documents());
        return new CompanyReviewResponse(r.id(),r.orgId(),r.status().name(),r.phase().name(),s.analyzerVersion(),
                s.criteria().periodStart(),s.criteria().periodEnd(),view.sourceChanged(),r.status()==CompanyEvidenceReview.Status.SUCCEEDED && Boolean.FALSE.equals(view.sourceChanged()),
                true,r.attempts(),r.errorCode(),r.issues(),
                s.targets().stream().map(t -> new Target(PdfAnalysisResponse.definition(t.indicator()),t.evidenceRule())).toList(),
                s.sites().stream().map(t -> new Site(t.id(),t.name(),t.revision())).toList(),
                s.documents().stream().map(d -> new Document(d.ref(),d.id(),d.kind().name(),d.fileName(),d.fingerprint(),base(r.id(),d))).toList(),
                sourceCatalog.stream().map(x -> new Source(x.ref(),x.kind(),x.content(),x.current(),x.verification(),x.siteId(),x.state(),x.indicatorId())).toList(),
                r.documents().stream().map(d -> new DocumentResult(d.ref(),d.status(),d.analysisId(),d.errorCode(),
                    IntStream.range(0,d.candidates().size()).mapToObj(n -> PdfAnalysisResponse.candidate(d.candidates().get(n),n,p -> {
                        var original=s.documents().stream().filter(x -> x.ref().equals(d.ref().substring(0,d.ref().lastIndexOf('#')))).findFirst().orElseThrow();
                        return base(r.id(),original)+p;
                    })).toList())).toList(),
                r.findings().stream().map(f -> new Finding(f.indicatorId(),f.siteId(),f.assessment().name(),f.summary(),f.missingFacts(),f.sourceRefs(),
                    f.task()==null?null:new Task(f.task().kind().name(),f.task().title(),f.task().description(),f.task().priority().name(),true))).toList(),r.createdAt(),r.updatedAt());
    }
    private static String base(long id,CompanyEvidenceReview.Document d) {
        return "/api/v1/evidence-reviews/"+id+"/documents/"+d.kind().name()+"/"+d.id()+"/pages/";
    }
}
