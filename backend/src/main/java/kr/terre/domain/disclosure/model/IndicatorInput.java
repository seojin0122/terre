package kr.terre.domain.disclosure.model;

/**
 * 근거를 받을 때 필요한 지표(근거항목) 정의. 지금 쓰는(active) 지표 한 줄이다.
 *
 * @param id            지표 번호
 * @param frameworkCode 공시 기준 코드
 * @param evidenceRule  채우는 방법 — corp 기업 입력 · map · diag · site · monitor 등
 * @param inputType     입력 방식 — text · number · file · csv · map · auto (없으면 null)
 * @param siteScoped    사업장마다 따로 받는 기업 입력 지표인지
 */
public record IndicatorInput(long id, String frameworkCode, String evidenceRule, String inputType, boolean siteScoped) {
}
