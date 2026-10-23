package kr.terre.domain.reference.model;

import java.util.Map;
import java.util.Set;

/** 검증된 초안 기준표를 저장하고 모든 표의 적용이 끝난 뒤 버전을 전환한다. */
public interface CompanyWorkbookApplyRepository {
    void lock();

    boolean hasActive(String kind);

    boolean isCurrent(String sha256, Set<String> kinds);

    Map<String, Long> save(CompanyWorkbookData data, String sha256, Set<String> presentSheets);

    void activate(Map<String, Long> versions);
}
