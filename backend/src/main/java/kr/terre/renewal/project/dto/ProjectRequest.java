package kr.terre.renewal.project.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 새 고객 프로젝트.
 *
 * @param regionCode 대상지 읍면동 코드
 * @param startMonth 시작월 (2026-10)
 */
public record ProjectRequest(@NotNull Long orgId, @NotBlank String regionCode,
                             @NotBlank @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])", message = "시작월은 2026-10 처럼 적어 주세요") String startMonth) {
}
