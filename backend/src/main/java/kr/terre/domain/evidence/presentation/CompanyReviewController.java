package kr.terre.domain.evidence.presentation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import kr.terre.domain.evidence.application.CompanyReviewService;
import kr.terre.domain.evidence.model.CompanyEvidenceReview;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class CompanyReviewController {
    private final CompanyReviewService reviews;
    public record Request(@NotNull LocalDate periodStart,@NotNull LocalDate periodEnd,Boolean retry) {}

    @PostMapping("/api/v1/organizations/{orgId}/evidence-reviews")
    public ResponseEntity<CompanyReviewResponse> start(@CurrentActor Actor actor,@PathVariable long orgId,@Valid @RequestBody Request request) {
        CompanyEvidenceReview.Criteria criteria;
        try { criteria=new CompanyEvidenceReview.Criteria(request.periodStart(),request.periodEnd()); }
        catch(IllegalArgumentException e) { throw new CustomException(ErrorCode.INVALID_REQUEST,e.getMessage()); }
        var result=CompanyReviewResponse.from(reviews.start(actor,orgId,criteria,Boolean.TRUE.equals(request.retry())));
        return ResponseEntity.status("PROCESSING".equals(result.status())?202:200).cacheControl(CacheControl.noStore()).body(result);
    }
    @GetMapping("/api/v1/organizations/{orgId}/evidence-reviews")
    public ResponseEntity<List<CompanyReviewResponse.HistoryResponse>> list(@CurrentActor Actor actor,@PathVariable long orgId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviews.list(actor,orgId).stream()
                .map(CompanyReviewResponse.HistoryResponse::from).toList());
    }
    @GetMapping("/api/v1/evidence-reviews/{id}")
    public ResponseEntity<CompanyReviewResponse> read(@CurrentActor Actor actor,@PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CompanyReviewResponse.from(reviews.read(actor,id)));
    }
    @GetMapping(value="/api/v1/evidence-reviews/{id}/documents/{kind}/{documentId}/pages/{page}",produces="image/jpeg")
    public ResponseEntity<byte[]> page(@CurrentActor Actor actor,@PathVariable long id,@PathVariable CompanyEvidenceReview.DocumentKind kind,
            @PathVariable long documentId,@PathVariable int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviews.page(actor,id,kind,documentId,page));
    }
}
