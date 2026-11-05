package kr.terre.domain.disclosure.model;

/**
 * 보고서 화면이 읽는 지표(근거항목) 한 줄. 지금 쓰는(active) 지표만 대상이다.
 *
 * @param id              지표 번호
 * @param frameworkCode   공시 기준 코드
 * @param code            지표 코드
 * @param name            이름
 * @param pillar          영역(전략 · 거버넌스 등). 없으면 null
 * @param evidenceRule    채우는 방법 — map · diag · cand · corp
 * @param evidenceClass   근거 분류 — SECURED · OBTAINABLE · CORP_INPUT. 없으면 null
 * @param guide           공시 항목이 요구하는 내용(summary, 없으면 requiredData). 없으면 null
 * @param disclosureCode  공시 항목 코드(없으면 code 로 본다)
 * @param disclosureName  공시 항목 이름(없으면 name 으로 본다)
 * @param leapStage       LEAP 단계(TNFD). 없으면 null
 * @param inputType       기업 입력 방식 — text · number · file 등. 없으면 null
 * @param siteScoped      사업장마다 따로 받는 기업 입력 지표인지
 */
public record IndicatorSummary(long id, String frameworkCode, String code, String name, String pillar,
		String evidenceRule, String evidenceClass, String guide, String disclosureCode, String disclosureName,
		String leapStage, String inputType, boolean siteScoped, String supplyChannel, String mvpScope) {
	/** 기존 조회 호출은 유지하고 준비 자료 메타가 없는 경우에만 null로 둔다. */
	public IndicatorSummary(long id, String frameworkCode, String code, String name, String pillar,
			String evidenceRule, String evidenceClass, String guide, String disclosureCode, String disclosureName,
			String leapStage, String inputType, boolean siteScoped) {
		this(id, frameworkCode, code, name, pillar, evidenceRule, evidenceClass, guide, disclosureCode,
				disclosureName, leapStage, inputType, siteScoped, null, null);
	}
}
