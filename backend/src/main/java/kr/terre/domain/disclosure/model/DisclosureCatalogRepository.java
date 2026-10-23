package kr.terre.domain.disclosure.model;

import java.time.LocalDate;
import java.util.List;

/** 기존 지표 번호와 기업의 근거 참조를 보존하면서 대조표 지표를 적용한다. */
public interface DisclosureCatalogRepository {
    int apply(List<DisclosureIndicator> indicators, String source, String dataVersion, LocalDate refDate);
}
