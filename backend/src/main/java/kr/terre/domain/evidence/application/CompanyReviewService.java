package kr.terre.domain.evidence.application;

import java.util.List;
import java.util.concurrent.Executor;
import kr.terre.domain.evidence.model.*;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.*;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.storage.AttachmentStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class CompanyReviewService {
    public record View(CompanyEvidenceReview review,Boolean sourceChanged) {}
    private final CompanyReviewRepository reviews;
    private final CompanyEvidenceSources sources;
    private final PdfScreener screener;
    private final OrganizationService organizations;
    private final CompanyReviewWorker worker;
    private final Executor executor;
    private final AttachmentStore files;
    private final MaterialAccessService materials;
    public CompanyReviewService(CompanyReviewRepository reviews,CompanyEvidenceSources sources,PdfScreener screener,
            OrganizationService organizations,CompanyReviewWorker worker,@Qualifier("companyReviewExecutor")Executor executor,AttachmentStore files,
            MaterialAccessService materials) {
        this.reviews=reviews;this.sources=sources;this.screener=screener;this.organizations=organizations;
        this.worker=worker;this.executor=executor;this.files=files;
        this.materials=materials;
    }
    public View start(Actor actor,long orgId,Criteria criteria,boolean retry) {
        if(actor.role()==MemberRole.CORP) throw new CustomException(ErrorCode.FORBIDDEN);
        access(actor,orgId);
        materials.checkCompanyStart(actor,orgId);
        Captured input;
        try { input=sources.capture(orgId,criteria,version()); }
        catch(CompanyEvidenceSources.InputTooLarge e) { throw new CustomException(ErrorCode.INVALID_REQUEST,e.getMessage()); }
        if(input.snapshot().targets().isEmpty())
            throw new CustomException(ErrorCode.INVALID_REQUEST,"회사에서 사용할 공시 기준과 활성 항목을 먼저 골라 주세요.");
        CompanyReviewRepository.Claim claim;
        try { claim=reviews.claim(orgId,actor.memberId(),input,retry); }
        catch(CompanyReviewBusy e) { throw new CustomException(ErrorCode.COMPANY_REVIEW_BUSY); }
        if(claim.acquired()) {
            try { executor.execute(() -> worker.run(actor,claim.review().id(),claim.token())); }
            catch(RuntimeException e) {
                reviews.finish(claim.review().id(),claim.token(),Status.FAILED,"REVIEW_QUEUE_FULL");
                throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
            }
        }
        var result=reviews.find(claim.review().id()).orElseThrow();
        materials.checkReviewRead(actor,result);
        boolean changed="SOURCE_CHANGED".equals(result.errorCode()) || result.issues().contains("SOURCE_CHANGED");
        return new View(result,result.status()==Status.PROCESSING?null:changed);
    }
    public View read(Actor actor,long id) {
        var review=authorizedReview(actor,id);
        // 진행 조회는 저장 상태만 읽는다. 현재 입력의 비교 실패로 과거 결과를 막지 않는다.
        if(review.status()==Status.PROCESSING) return new View(review,null);
        if(!version().equals(review.snapshot().analyzerVersion())) return new View(review,true);
        try {
            return new View(review,!sources.capture(review.orgId(),review.snapshot().criteria(),version()).fingerprint().equals(review.inputHash()));
        } catch(CompanyEvidenceSources.InputTooLarge e) {
            return new View(review,true);
        } catch(RuntimeException e) {
            log.warn("회사 검토 자료 변경 여부 확인 실패 reviewId={}",id);
            return new View(review,null);
        }
    }
    public List<History> list(Actor actor,long org) {
        access(actor,org);
        return reviews.list(org);
    }
    public byte[] page(Actor actor,long id,DocumentKind kind,long documentId,int page) {
        var review=authorizedReview(actor,id);
        var document=review.snapshot().documents().stream().filter(d -> d.kind()==kind && d.id()==documentId)
                .findFirst().orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND));
        if(kind==DocumentKind.UPLOAD) materials.checkUploadRead(actor,documentId);
        if(page<1 || page>PdfAnalysis.MAX_PAGE_COUNT) throw new CustomException(ErrorCode.INVALID_REQUEST);
        // 사본을 쓰는 동안만 연다(오브젝트 저장에서는 내려받은 사본이라 수명이 있다)
        try(var copy=sources.open(review.orgId(),document)
                .orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND))) {
            var path=copy.path();
            try {
                if(!files.fingerprint(path).equals(document.fingerprint())) throw new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND);
            } catch(java.io.IOException e) { throw new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND); }
            try {
                return screener.renderPage(path,document.fileName(),page,document.fingerprint())
                        .orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND));
            } catch(CustomException e) { throw e; }
            catch(RuntimeException e) { throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
        }
    }
    private CompanyEvidenceReview authorizedReview(Actor actor,long id) {
        var review=reviews.find(id).orElseThrow(() -> new CustomException(ErrorCode.COMPANY_REVIEW_NOT_FOUND));
        access(actor,review.orgId());
        materials.checkReviewRead(actor,review);
        return review;
    }
    private String version() { return screener.version()+":company-review-v7"; }
    private void access(Actor actor,long org) {
        if(actor.role()==MemberRole.CORP && (actor.orgId()==null || actor.orgId()!=org)
                || organizations.nameOf(org).isEmpty()) throw new CustomException(ErrorCode.COMPANY_REVIEW_NOT_FOUND);
    }
}
