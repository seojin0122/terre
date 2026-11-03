package kr.terre.domain.evidence.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 보고서가 읽는 근거 한 줄(사업장 하나 또는 기업 공통). 진단 자동 근거(origin_key='assessment')는 그 진단 때의
 * 사업장 입력 번호(assessmentSiteInputRevision)와 지금 사업장 입력 번호(siteCurrentInputRevision)를 함께 들고 있다가,
 * isCurrent()로 "지금 사업장 정보와 일치하는 자동 근거인지"를 판단한다. 기업 입력(manual) 근거는 이 비교와 무관하게 항상 현재다.
 *
 * @param evidenceClass 근거 분류 — SECURED · OBTAINABLE · CORP_INPUT
 * @param originKey     만든 곳 — assessment(진단 자동) · manual(기업 입력)
 */
public record EvidenceReportRow(long indicatorId, Long siteId, String sourceKind, String sourceLabel,
		String evidenceClass, String verification, String valueText, BigDecimal valueNum, String unit,
		Long uploadId, String fileName, String originKey, OffsetDateTime updatedAt, Long assessmentSiteInputRevision,
		Long siteCurrentInputRevision) {

	/** 진단 자동 근거면 지금 사업장 입력과 일치할 때만 현재 근거다. 기업 입력은 항상 현재다. */
	public boolean isCurrent() {
		return !"assessment".equals(originKey)
				|| (assessmentSiteInputRevision != null && assessmentSiteInputRevision.equals(siteCurrentInputRevision));
	}

	/** 충족 판정에 쓸 근거인지: 현재 근거이고, 근거 분류가 기업입력 미충족(CORP_INPUT)이 아니어야 한다. */
	public boolean qualifies() {
		return isCurrent() && !CorpEvidence.CLASS_OPEN.equals(evidenceClass);
	}
}
