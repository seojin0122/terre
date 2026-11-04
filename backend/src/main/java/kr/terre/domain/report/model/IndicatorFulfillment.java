package kr.terre.domain.report.model;

import java.util.List;

/**
 * 근거항목 하나의 충족 · 설명 완료 · 미충족 상태 판정. 사람이 "다 됐다"고 고르지 않고, 사업장마다 쌓인 근거 유무로 정한다.
 * 어떤 근거가 "쌓였다"로 치는지(진단 자동 근거 · 기업 입력 충족 등)는 evidence 도메인이 이미 판정해 사업장별 사실로 넘긴다.
 * 이 클래스는 그 사실들을 사업장별(siteScoped) · 기업 전체로 모을 때의 규칙만 다룬다.
 */
public final class IndicatorFulfillment {

	private IndicatorFulfillment() {
	}

	/** 충족 · 설명 완료 · 미충족 */
	public enum Status {
		FULFILLED, EXPLAINED, OPEN
	}

	/** 사업장 하나의 충족 여부와(미충족이면) 설명 완료 여부 */
	public record SiteState(long siteId, boolean qualifies, boolean explained) {
	}

	/** 충족이면 FULFILLED, 아니면 설명 완료 여부로 EXPLAINED · OPEN */
	public static Status statusOf(boolean fulfilled, boolean explained) {
		return fulfilled ? Status.FULFILLED : explained ? Status.EXPLAINED : Status.OPEN;
	}

	/**
	 * 사업장 구분 없는 근거항목(기업 공통) 또는 사업장 하나로 좁혀 볼 때의 판정.
	 * 충족했으면 설명은 보지 않는다(충족과 설명 완료는 겹치지 않는다).
	 */
	public static Status singleScope(boolean qualifies, boolean explained) {
		return statusOf(qualifies, explained);
	}

	/**
	 * 사업장별 근거항목의 기업 전체 판정. 등록한 사업장 모두가 충족해야 기업 전체가 충족이다.
	 * 충족하지 못한 사업장이 모두(남은 사업장 전부) 설명을 적었으면 설명 완료다. 등록한 사업장이 없으면 미충족이다.
	 */
	public static Status acrossSites(List<SiteState> sites) {
		if (sites.isEmpty()) {
			return Status.OPEN;
		}
		boolean fulfilled = sites.stream().allMatch(SiteState::qualifies);
		boolean explained = !fulfilled && sites.stream().allMatch(s -> s.qualifies() || s.explained());
		return statusOf(fulfilled, explained);
	}

	/**
	 * 근거는 사업장마다 쌓이지만 못 채운 이유는 기업 공통 하나뿐인 근거항목(지도 · 진단 · 사업장 자동 근거)의 기업 전체 판정.
	 * 등록한 사업장 모두가 충족해야 충족이고, 아니면 공통 사유가 있을 때 설명 완료다. 공통 사유는 사업장 등록과 무관하므로
	 * 사업장이 없어도 사유가 있으면 설명 완료다.
	 *
	 * @param siteQualifies    등록한 사업장마다 충족 여부
	 * @param commonExplained  기업 공통 못 채운 이유가 있는지
	 */
	public static Status acrossSitesWithCommonReason(List<Boolean> siteQualifies, boolean commonExplained) {
		// 1) 사업장이 하나 이상이고 모두 충족했을 때만 충족(빈 목록의 allMatch=true 를 충족으로 치지 않는다)
		boolean fulfilled = !siteQualifies.isEmpty() && siteQualifies.stream().allMatch(Boolean::booleanValue);
		// 2) 충족이 먼저, 아니면 공통 사유 유무로 설명 완료 · 미충족
		return statusOf(fulfilled, commonExplained);
	}
}
