package kr.terre.domain.evidence.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 저장된 기업 입력 근거 한 줄(출처 키 manual).
 *
 * @param verification 신뢰도 — PREDICTED(검증 전) · VERIFIED(검증 완료)
 * @param evidenceClass 근거 분류 — SECURED(입력 방식에 맞게 채움) · CORP_INPUT(아직 못 채움)
 * @param fileName     붙인 첨부 파일 이름. 없으면 null
 */
public record ManualEvidence(String valueText, BigDecimal valueNum, String unit, String sourceLabel,
		String verification, String evidenceClass, Long uploadId, String fileName, OffsetDateTime updatedAt) {
}
