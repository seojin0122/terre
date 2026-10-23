package kr.terre.domain.disclosure.application;

import kr.terre.domain.disclosure.model.DisclosureIndicator;

/** 다른 도메인이 공시 지표를 적용할 때 사용하는 공개 입력 계약. */
public record DisclosureIndicatorInput(
        String framework, String code, String name, String disclosureCode, String disclosureName,
        String disclosureNameOrig, String summary, String leapStage, String evidenceClass,
        String supplyChannel, String inputType, String mvpScope, String crosswalkTnfd,
        String crosswalkEsrs, int sort) {

    DisclosureIndicator toModel() {
        return new DisclosureIndicator(framework, code, name, disclosureCode, disclosureName,
                disclosureNameOrig, summary, leapStage, evidenceClass, supplyChannel, inputType,
                mvpScope, crosswalkTnfd, crosswalkEsrs, sort);
    }
}
