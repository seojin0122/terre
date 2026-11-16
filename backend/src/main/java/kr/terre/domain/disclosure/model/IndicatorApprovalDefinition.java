package kr.terre.domain.disclosure.model;

/** 문서 후보를 승인할 때 대조하는 현재 항목의 의미·입력 정의. 저장할 때까지 같은 정의를 잠근다. */
public record IndicatorApprovalDefinition(long id, String frameworkCode, String code, String name,
        String requirements, String disclosureName, String evidenceRule, String inputType, boolean siteScoped) {}
