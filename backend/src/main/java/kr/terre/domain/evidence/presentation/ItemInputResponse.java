package kr.terre.domain.evidence.presentation;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import kr.terre.domain.evidence.application.ItemInputView;
import kr.terre.domain.evidence.model.ExplanationKind;
import kr.terre.domain.evidence.model.ManualEvidence;
import kr.terre.domain.evidence.model.SavedExplanation;

/**
 * 근거 입력 · 못 채운 이유 저장의 응답: 그 근거항목에 저장된 기업 입력 상태.
 * 필드 이름은 frontend/src/lib/api.ts 의 ReportItem 의 id · evidence · explanation 과 같다(ReportItem 의 일부).
 * 충족 · 설명 완료 상태와 근거항목 정의 · 자동 근거는 보고서 목록(GET /report/items, #59)이 준다.
 *
 * @param id          근거항목(지표) 번호
 * @param siteId      사업장별 근거항목이면 그 사업장, 기업 공통이면 null
 * @param evidence    기업 입력 근거. 없으면 null
 * @param explanation 못 채운 이유. 없으면 null
 */
public record ItemInputResponse(long id, Long siteId, Evidence evidence, Explanation explanation) {

	/**
	 * 기업 입력 근거(ItemEvidence 와 같은 이름).
	 *
	 * @param verification POTENTIAL 검증 전 · VERIFIED 검증 완료. 새 기업 입력은 POTENTIAL 이고, 이미 있는 근거를 고쳐도 그대로다
	 * @param filled       입력 방식에 맞게 채웠는지(근거 분류 SECURED). 내용을 모두 비우면 false
	 */
	public record Evidence(String valueText, BigDecimal valueNum, String unit, String sourceKind, String sourceLabel,
			String verification, Long uploadId, String fileName, OffsetDateTime updatedAt, boolean filled) {
	}

	/** 못 채운 이유(ItemExplanation 과 같은 이름). 추정값이면 사유(reason)는 null 이고 산출 방법 · 가정을 따로 준다. */
	public record Explanation(ExplanationKind kind, String reason, String plan, String estimateValue, String method,
			String assumption, OffsetDateTime updatedAt) {
	}

	public static ItemInputResponse from(ItemInputView view) {
		return new ItemInputResponse(view.indicatorId(), view.siteId(), evidenceOf(view.evidence()),
				explanationOf(view.explanation()));
	}

	private static Evidence evidenceOf(ManualEvidence e) {
		if (e == null) {
			return null;
		}
		return new Evidence(e.valueText(), e.valueNum(), e.unit(), "MANUAL", e.sourceLabel(),
				"VERIFIED".equals(e.verification()) ? "VERIFIED" : "POTENTIAL", e.uploadId(), e.fileName(),
				e.updatedAt(), "SECURED".equals(e.evidenceClass()));
	}

	private static Explanation explanationOf(SavedExplanation x) {
		if (x == null) {
			return null;
		}
		boolean estimate = x.kind() == ExplanationKind.ESTIMATE;
		return new Explanation(x.kind(), estimate ? null : x.reason(), x.plan(), x.estimateValue(), x.method(),
				x.assumption(), x.updatedAt());
	}
}
