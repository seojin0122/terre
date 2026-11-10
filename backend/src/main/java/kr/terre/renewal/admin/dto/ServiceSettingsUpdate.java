package kr.terre.renewal.admin.dto;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 관리자가 바꿀 수 있는 열람 정책과 역할별 종 정보 표시 항목. */
public record ServiceSettingsUpdate(
        @NotNull Boolean paywallEnabled,
        @NotNull List<String> freeIssueGroups,
        @NotNull BigDecimal freeIssueLimit,
        @NotNull Map<String, List<String>> speciesFieldsByRole) {
}
