package kr.terre.domain.inquiry.model;

import java.time.LocalDate;
import java.util.Optional;

/** 문의 저장 포트. 회원·사업장은 접수 트랜잭션 동안 변경되지 않게 확인한다. */
public interface InquiryRepository {
    record Submitter(String role, String status, Long orgId, boolean organizationPresent) {}
    Optional<Submitter> submitter(long memberId);
    boolean lockSite(long siteId, long orgId);
    InquiryReceipt create(long orgId, long memberId, InquiryDraft draft, LocalDate day);
}
