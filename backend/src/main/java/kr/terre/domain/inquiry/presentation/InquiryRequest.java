package kr.terre.domain.inquiry.presentation;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 기존 요청을 유지하며, 선택한 진단·이슈·활동은 선택적으로 구조화해 검증한다. */
public record InquiryRequest(
        @NotBlank @Size(max = 40) String type,
        @Size(max = 40) String activityGroup,
        @Positive Long siteId,
        @NotBlank @Size(max = 100) String contactName,
        @NotBlank @Email @Size(max = 320) String email,
        @Size(max = 60) String wishPeriod,
        @Size(max = 3000) String message,
        boolean agree,
        @Positive Long assessmentId,
        @Size(max = 40) String issueCode,
        @Size(max = 40) String activityCode) {}
