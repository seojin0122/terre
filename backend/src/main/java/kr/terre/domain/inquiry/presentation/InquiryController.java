package kr.terre.domain.inquiry.presentation;

import jakarta.validation.Valid;
import kr.terre.domain.inquiry.application.InquiryService;
import kr.terre.domain.inquiry.model.InquiryDraft;
import kr.terre.domain.inquiry.model.InquiryType;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/inquiries")
@RequiredArgsConstructor
public class InquiryController {
    private final InquiryService service;

    @PostMapping
    public ResponseEntity<InquiryCreated> create(@CurrentActor Actor actor, @Valid @RequestBody InquiryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(InquiryCreated.from(service.create(actor, toDraft(request))));
    }

    static InquiryDraft toDraft(InquiryRequest request) {
        InquiryType type;
        try { type = InquiryType.valueOf(request.type()); }
        catch (IllegalArgumentException | NullPointerException ex) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "문의 유형을 확인해 주세요.");
        }
        try {
            return new InquiryDraft(type, request.activityGroup(), request.siteId(), request.contactName(), request.email(),
                    request.wishPeriod(), request.message(), request.agree(), request.assessmentId(), request.issueCode(), request.activityCode());
        } catch (IllegalArgumentException ex) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, ex.getMessage());
        }
    }
}
