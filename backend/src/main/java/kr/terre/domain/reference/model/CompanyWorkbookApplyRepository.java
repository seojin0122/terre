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

    /** 현재 KSIC 전체와 대조해 일부 업종의 후보가 조용히 빠지는 적용을 막는다. */
    Set<String> mappingIndustryCodes();

    boolean isCurrentMapping(String sha256);

    /** 기존 목록·연결만 갱신하고 압력 근거와 출처를 기존 적용 이력에 남긴다. */
    long saveMapping(IndustryMappingWorkbook data, String sha256);

    void activate(Map<String, Long> versions);
}
