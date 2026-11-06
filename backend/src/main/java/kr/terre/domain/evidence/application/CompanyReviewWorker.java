package kr.terre.domain.evidence.application;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import kr.terre.domain.evidence.model.*;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.*;
import kr.terre.global.exception.CustomException;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.storage.AttachmentStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 외부 호출 사이에 진행을 저장한다. 재시도는 완료 문서 분석을 재사용한다. */
@Service
@RequiredArgsConstructor
public class CompanyReviewWorker {
    private final CompanyReviewRepository reviews;
    private final CompanyEvidenceSources sources;
    private final PdfAnalysisService pdfs;
    private final PdfScreener screener;
    private final AttachmentStore files;
    private final CompanyEvidenceAnalyzer analyzer;
    private final CompanyReviewSourceChunks sourceChunks;
    private final MaterialAccessService materials;

    public void run(Actor actor,long id,String token) {
        var review=reviews.find(id).orElseThrow();
        var snapshot=review.snapshot();
        List<DocumentResult> documents=new ArrayList<>(review.documents());
        List<Finding> findings=new ArrayList<>();
        List<String> issues=new ArrayList<>();
        try {
            if(!save(actor,id,token,Phase.DOCUMENTS,documents,findings,issues)) return;
            if(inputChanged(review)) {
                reviews.finish(id,token,Status.FAILED,"SOURCE_CHANGED");return;
            }
            var definitions=snapshot.targets().stream().map(Target::indicator).toList();
            for(var doc:snapshot.documents()) {
                for(int offset=0;offset<definitions.size();offset+=100) {
                    var batch=definitions.subList(offset,Math.min(offset+100,definitions.size()));
                    String ref=doc.ref()+"#"+(offset/100);
                    if(doc.kind()==DocumentKind.UPLOAD && !materials.automaticAnalysisAllowed(actor,doc.id())) {
                        documents.removeIf(d -> d.ref().equals(ref));
                        documents.add(new DocumentResult(ref,"POLICY_EXCLUDED",null,List.of(),batch,"MANUAL_REVIEW_REQUIRED"));
                        continue;
                    }
                    var previous=documents.stream().filter(d -> d.ref().equals(ref)).findFirst();
                    if(previous.isPresent() && complete(previous.get().status())) continue;
                    if(!save(actor,id,token,Phase.DOCUMENTS,documents,findings,issues)) return;
                    documents.removeIf(d -> d.ref().equals(ref));
                    DocumentResult result=analyze(actor,review.orgId(),doc,ref,batch,previous.isPresent());
                    documents.add(result);
                    if(!save(actor,id,token,Phase.DOCUMENTS,documents,findings,issues)) return;
                }
            }
            for(var d:documents) if(!complete(d.status())) issues.add(d.ref()+":"+d.status()+":"+d.errorCode());
            boolean documentsComplete=issues.isEmpty();
            var items=CompanyReviewRules.items(snapshot,documents);
            var pending=new ArrayDeque<List<ReviewItem>>();
            for(int offset=0;offset<items.size();offset+=20) {
                pending.addLast(items.subList(offset,Math.min(offset+20,items.size())));
            }
            int batchIndex=0;
            while(!pending.isEmpty()) {
                var batch=pending.removeFirst();
                var request=new Request(snapshot.criteria().periodStart().toString(),snapshot.criteria().periodEnd().toString(),batch,documentsComplete);
                boolean overLimit=batch.stream().anyMatch(i -> i.sources().size()>500
                        || i.sources().stream().anyMatch(s -> s.content().length()>30000));
                if(!save(actor,id,token,Phase.REVIEW,documents,findings,issues)) return;
                var result=overLimit?new Result(List.of(),"REVIEW_CONTEXT_LIMIT"):analyzer.review(request);
                if(result!=null && "REVIEW_CONTEXT_LIMIT".equals(result.errorCode()) && batch.size()>1) {
                    int mid=batch.size()/2;
                    pending.addFirst(batch.subList(mid,batch.size()));
                    pending.addFirst(batch.subList(0,mid));
                    continue;
                }
                if(result!=null && "REVIEW_CONTEXT_LIMIT".equals(result.errorCode()) && batch.size()==1) {
                    var chunked=sourceChunks.review(request,() -> save(actor,id,token,Phase.REVIEW,documents,findings,issues));
                    if(chunked==null) return;
                    result=chunked.result();
                    issues.addAll(chunked.issues());
                }
                try { findings.addAll(CompanyReviewRules.validate(request,result)); }
                catch(IllegalArgumentException e) {
                    issues.add("REVIEW_BATCH:"+batchIndex+":"+(result==null || result.errorCode()==null?"INVALID_REVIEW_OUTPUT":result.errorCode()));
                    for(var item:batch) findings.add(CompanyReviewRules.fallback(item,"종합 분석을 완료하지 못했습니다. 기존 자료를 직접 확인해 주세요.",TaskKind.UPDATE_ANALYSIS));
                }
                batchIndex++;
                if(!save(actor,id,token,Phase.REVIEW,documents,findings,issues)) return;
            }
            // 처리 중 추가·수정된 자료를 과거 입력에 섞지 않는다. 원래 시점의 결과를 남기고 다시 검토하도록 알린다.
            if(inputChanged(review)) issues.add("SOURCE_CHANGED");
            if(!save(actor,id,token,Phase.REVIEW,documents,findings,issues)) return;
            reviews.finish(id,token,issues.isEmpty()?Status.SUCCEEDED:Status.PARTIAL,null);
        } catch(RuntimeException e) {
            reviews.finish(id,token,Status.FAILED,"REVIEW_PROCESSING_FAILED");
        }
    }

    private boolean inputChanged(CompanyEvidenceReview review) {
        var snapshot=review.snapshot();
        try {
            return !sources.capture(review.orgId(),snapshot.criteria(),snapshot.analyzerVersion()).fingerprint().equals(review.inputHash());
        } catch(CompanyEvidenceSources.InputTooLarge e) { return true; }
    }

    private DocumentResult analyze(Actor actor,long org,Document doc,String ref,List<PdfAnalysis.Definition> definitions,boolean retry) {
        if(!doc.fileName().toLowerCase(Locale.ROOT).endsWith(".pdf"))
            return new DocumentResult(ref,"UNSUPPORTED",null,List.of(),definitions,"MANUAL_REVIEW_REQUIRED");
        // 사본을 쓰는 동안만 연다(오브젝트 저장에서는 내려받은 사본이라 수명이 있다)
        try(var copy=sources.open(org,doc).orElse(null)) {
            if(copy==null || !files.fingerprint(copy.path()).equals(doc.fingerprint()))
                return new DocumentResult(ref,"FAILED",null,List.of(),definitions,"FILE_CHANGED_OR_UNAVAILABLE");
            if(doc.kind()==DocumentKind.UPLOAD) {
                var ids=definitions.stream().map(PdfAnalysis.Definition::id).toList();
                var pdf=retry?pdfs.analyze(actor,doc.id(),ids,true):pdfs.analyze(actor,doc.id(),ids);
                if(!pdf.fileSha256().equals(doc.fingerprint()))
                    return new DocumentResult(ref,"FAILED",null,List.of(),definitions,"FILE_CHANGED_OR_UNAVAILABLE");
                if(!pdf.indicators().equals(definitions))
                    return new DocumentResult(ref,"FAILED",pdf.id(),List.of(),definitions,"INDICATORS_CHANGED");
                return new DocumentResult(ref,pdf.status().name(),pdf.id(),pdf.candidates(),definitions,pdf.errorCode());
            }
            var result=screener.analyze(copy.path(),doc.fileName(),definitions);
            return new DocumentResult(ref,result.status().name(),null,result.candidates(),definitions,result.errorCode());
        } catch(Exception e) {
            return new DocumentResult(ref,"FAILED",null,List.of(),definitions,"DOCUMENT_PROCESSING_FAILED");
        }
    }
    private boolean save(Actor actor,long id,String token,Phase phase,List<DocumentResult> docs,List<Finding> items,List<String> issues) {
        var review=reviews.find(id).orElseThrow();
        // ADMIN도 현재 자동 분석 정책을 따라야 하며, 추출이 끝난 후보·분할 종합도 예외가 아니다.
        try {
            materials.checkCompanyStart(actor,review.orgId());
            for(var document:review.snapshot().documents()) {
                if(document.kind()==DocumentKind.UPLOAD && !materials.automaticAnalysisAllowed(actor,document.id())) {
                    reviews.finish(id,token,Status.FAILED,"SOURCE_CHANGED");
                    return false;
                }
            }
        } catch(CustomException inaccessible) {
            reviews.finish(id,token,Status.FAILED,"SOURCE_CHANGED");
            return false;
        }
        return reviews.checkpoint(id,token,phase,List.copyOf(docs),List.copyOf(items),List.copyOf(issues));
    }
    private boolean complete(String status) { return "SUCCEEDED".equals(status)||"NO_EVIDENCE".equals(status); }
}
