package kr.terre.domain.evidence.model;

import java.time.OffsetDateTime;

/** 저장된 못 채운 이유(설명 완료) 한 줄. 추정값이면 reason 에 산출 방법 · 가정이 함께 적혀 있다. */
public record SavedExplanation(ExplanationKind kind, String reason, String plan, String estimateValue, String method,
		String assumption, OffsetDateTime updatedAt) {
}
