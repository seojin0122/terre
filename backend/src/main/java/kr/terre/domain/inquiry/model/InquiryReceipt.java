package kr.terre.domain.inquiry.model;

/** 저장된 문의 접수 결과. 금액·추정 견적은 만들지 않는다. */
public record InquiryReceipt(long id, String ticketNo, InquiryStatus status) {}
