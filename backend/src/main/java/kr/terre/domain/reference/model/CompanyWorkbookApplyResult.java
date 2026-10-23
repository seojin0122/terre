package kr.terre.domain.reference.model;

import java.util.Map;

/** 원본 값 없이 적용 여부와 생성한 버전·표별 건수만 반환한다. */
public record CompanyWorkbookApplyResult(boolean applied, Map<String, Long> versions,
                                         Map<String, Integer> rowCounts) {
    public CompanyWorkbookApplyResult {
        versions = Map.copyOf(versions);
        rowCounts = Map.copyOf(rowCounts);
    }
}
