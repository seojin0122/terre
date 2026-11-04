package kr.terre.domain.inquiry.presentation;

import kr.terre.domain.inquiry.model.InquiryReceipt;

/** 원본의 HTTP 201 응답 계약. */
public record InquiryCreated(long id, String ticketNo, String status) {
    public static InquiryCreated from(InquiryReceipt receipt) {
        return new InquiryCreated(receipt.id(), receipt.ticketNo(), receipt.status().name());
    }
}
