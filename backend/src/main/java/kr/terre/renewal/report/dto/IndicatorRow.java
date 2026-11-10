package kr.terre.renewal.report.dto;

import java.util.List;

/**
 * 공시 근거항목 하나와 그 근거. 지표(공시 항목, disclosureCode) 하나에 근거항목이 여러 개 붙는다.
 *
 * @param code        근거항목 번호
 * @param name        근거항목 이름
 * @param pillar      공시 항목을 묶는 영역(거버넌스 · 전략 …)
 * @param rule        Terre 가 채우는 방식: map(위치 분석) · diag(진단) · site(사업장 등록 값) · corp(기업 입력) · monitor(활동 · 모니터링)
 * @param state       근거 분류(근거를 어디서 얻는지): SECURED(확보완료) · OBTAINABLE(확보가능) · CORP_INPUT(기업입력)
 * @param hint        다음에 할 일을 알려 주는 짧은 안내
 * @param guide       공시 항목이 요구하는 내용
 * @param inputType   기업 입력 방식(대조표 07 input_type): text 글 · number 숫자 · file 근거 파일
 * @param fulfilled   근거가 실제로 채워졌는지(충족)
 * @param status      FULFILLED(충족) · EXPLAINED(설명 완료: 해당 없음 · 측정 불가) · OPEN(미충족)
 * @param explanation 못 채운 사유(설명 완료일 때). 사업장별 근거항목의 기업 단위 보기에서는 null(사업장마다 sites 에)
 * @param siteScoped  사업장별로 받는 기업 입력 근거항목인지(07 의 근거항목 이름이나 요약에 '사업장별')
 * @param sites       사업장별 근거항목의 사업장마다 상태. 사업장별이 아니면 빈 목록
 */
public record IndicatorRow(long indicatorId, String code, String name, String pillar, String rule, String state,
                           String hint, String guide, List<EvidenceItem> evidence, String disclosureCode,
                           String disclosureName, String disclosureNameOrig, String leapStage, String inputType,
                           String supplyChannel, String mvpScope, boolean fulfilled, String status,
                           Explanation explanation, boolean siteScoped, List<SiteState> sites) {

    /**
     * @param kind NOT_MATERIAL(해당 없음: 중요하지 않음) · NOT_MEASURABLE(측정 불가) · ESTIMATE(추정값, Potential).
     *             추정값이면 reason 이 산출 방법 · 가정이고 estimateValue 가 값이다
     * @param plan 측정 불가일 때 개선 계획
     */
    public record Explanation(String kind, String reason, String plan, String estimateValue, String updatedAt,
                              String method, String assumption) {
        public Explanation(String kind, String reason, String plan, String estimateValue, String updatedAt) {
            this(kind, reason, plan, estimateValue, updatedAt, null, null);
        }
    }

    /** 사업장별 근거항목의 사업장 하나: 충족 · 설명 완료 · 미충족과 그 사업장의 사유 */
    public record SiteState(long siteId, String siteName, boolean fulfilled, String status, Explanation explanation) {
    }

    /** 근거 목록만 바꾼 사본(무료 이용에서 잠긴 이슈 이름을 가릴 때) */
    public IndicatorRow withEvidence(List<EvidenceItem> e) {
        return new IndicatorRow(indicatorId, code, name, pillar, rule, state, hint, guide, e, disclosureCode, disclosureName,
                disclosureNameOrig, leapStage, inputType, supplyChannel, mvpScope, fulfilled, status, explanation, siteScoped, sites);
    }
}
