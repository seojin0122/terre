package kr.terre.domain.reference.model;

import java.util.Map;
import java.util.Set;

/** 검증된 초안 기준표를 저장하고 모든 표의 적용이 끝난 뒤 버전을 전환한다. */
public interface CompanyWorkbookApplyRepository {
    void lock();

    boolean hasActive(String kind);

    boolean isCurrent(String sha256, Set<String> kinds);

    /** 실제 승계할 최신 활성 버전과 기존 발전원 목록에 함께 존재하는 압력 코드를 조회한다. */
    Map<String, Set<String>> activeEnergyPressureCodes();

    Map<String, Long> save(CompanyWorkbookData data, String sha256, Set<String> presentSheets);

    void activate(Map<String, Long> versions);
}
