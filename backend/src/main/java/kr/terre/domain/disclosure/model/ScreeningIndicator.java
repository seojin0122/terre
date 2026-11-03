package kr.terre.domain.disclosure.model;

/** 분석 요청 당시의 활성 근거항목 정의. 로컬 ID를 코드에 고정하지 않는다. */
public record ScreeningIndicator(long id, String framework, String code, String name, String requirements,
        String inputType, boolean siteScoped) {}
