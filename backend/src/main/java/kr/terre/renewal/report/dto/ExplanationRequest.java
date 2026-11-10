package kr.terre.renewal.report.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 못 채운 근거항목의 사유(설명 완료).
 *
 * @param kind          NOT_MATERIAL(해당 없음: 중요하지 않음) · NOT_MEASURABLE(측정 불가) · ESTIMATE(추정값, 기능명세 22행)
 * @param reason        사유. 추정값이면 산출 방법 · 가정
 * @param plan          개선 계획(측정 불가일 때 꼭)
 * @param estimateValue 추정값(추정값일 때 꼭, 단위까지 글로)
 */
public record ExplanationRequest(@NotBlank String kind, @Size(max = 2000) String reason,
                                 @Size(max = 2000) String plan, @Size(max = 200) String estimateValue,
                                 @Size(max = 2000) String method, @Size(max = 2000) String assumption) {
    public ExplanationRequest(String kind, String reason, String plan, String estimateValue) {
        this(kind, reason, plan, estimateValue, null, null);
    }
}
