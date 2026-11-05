package kr.terre.domain.disclosure.model;

import java.util.List;

/** 현재 대조표의 공식 대응 원문과 근거항목 정의를 읽는다. */
public interface IndicatorCrosswalkRepository {
    record Definition(long id, String framework, String code, String name, String disclosure,
            String rule, String inputType, boolean siteScoped, String crossTnfd, String crossEsrs) {}
    List<Definition> findActive();
}
