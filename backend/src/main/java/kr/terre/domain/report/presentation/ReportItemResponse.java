package kr.terre.domain.report.presentation;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kr.terre.domain.report.application.ReportItemQueryService.EvidenceView;
import kr.terre.domain.report.application.ReportItemQueryService.ExplanationView;
import kr.terre.domain.report.application.ReportItemQueryService.Item;
import kr.terre.domain.report.application.ReportItemQueryService.SiteView;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;

/**
 * GET /report/items 의 항목 하나. 필드 이름은 frontend/src/lib/api.ts 의 ReportItem 과 같다.
 *
 * @param id           근거항목 고유 번호(지금은 지표 번호 그대로)
 * @param requiredData 필요한 자료(ReportItemQueryService.Item.guide 의 공개 이름)
 * @param status       met(충족) · explained(설명 완료) · unmet(미충족)
 */
public record ReportItemResponse(long id, String code, String name, String pillar, String disclosureCode,
		String disclosureName, String leapStage, String evidenceClass, String inputType, String requiredData,
		String status, Evidence evidence, Explanation explanation, List<Site> sites, String rule,
		String supplyChannel, String mvpScope, boolean siteScoped) {

	/** 사업장별 지표에서 각 사업장의 판정과 실제 근거·설명을 잃지 않고 제공한다. */
	public record Site(long siteId, String siteName, String status, Evidence evidence, Explanation explanation) {
	}

	/** frontend 의 ItemEvidence 와 같은 이름. 충족일 때만 있고, 아니면 null. */
	public record Evidence(String valueText, BigDecimal valueNum, String unit, String sourceKind, String sourceLabel,
			String verification, Long uploadId, String fileName, OffsetDateTime updatedAt) {
	}

	/** frontend 의 ItemExplanation 과 같은 이름. 설명 완료일 때만 있고, 아니면 null. */
	public record Explanation(String kind, String reason, String plan, String estimateValue, String method,
			String assumption, OffsetDateTime updatedAt) {
	}

	public static ReportItemResponse from(Item item) {
		return new ReportItemResponse(item.indicatorId(), item.code(), item.name(), item.pillar(),
				item.disclosureCode(), item.disclosureName(), item.leapStage(), item.evidenceClass(),
				item.inputType(), item.guide(), statusOf(item.status()), evidenceOf(item.evidence()),
				explanationOf(item.explanation()), item.sites().stream().map(ReportItemResponse::siteOf).toList(),
				item.rule(), item.supplyChannel(), item.mvpScope(), item.siteScoped());
	}

	private static Site siteOf(SiteView site) {
		return new Site(site.siteId(), site.siteName(), statusOf(site.status()), evidenceOf(site.evidence()),
				explanationOf(site.explanation()));
	}

	private static String statusOf(Status status) {
		return switch (status) {
			case FULFILLED -> "met";
			case EXPLAINED -> "explained";
			case OPEN -> "unmet";
		};
	}

	private static Evidence evidenceOf(EvidenceView e) {
		if (e == null) {
			return null;
		}
		return new Evidence(e.valueText(), e.valueNum(), e.unit(), e.sourceKind(), e.sourceLabel(), e.verification(),
				e.uploadId(), e.fileName(), e.updatedAt());
	}

	private static Explanation explanationOf(ExplanationView x) {
		if (x == null) {
			return null;
		}
		return new Explanation(x.kind(), x.reason(), x.plan(), x.estimateValue(), x.method(), x.assumption(),
				x.updatedAt());
	}
}
