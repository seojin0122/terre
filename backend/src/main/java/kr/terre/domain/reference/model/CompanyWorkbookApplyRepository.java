package kr.terre.domain.reference.model;

import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    List<IndustryMappingVersion> mappingVersions();

    Optional<IndustryMappingVersion> mappingVersion(long id);

    /** 현재 정책의 검증 가능한 스냅샷 중 같은 파일로 만든 이력을 찾는다. */
    Optional<IndustryMappingVersion> mappingVersionBySha(String sha256);

    /** 기존 목록·연결과 복원 스냅샷을 저장한다. 활성 전환은 모든 저장이 끝난 뒤 호출한다. */
    long saveMapping(IndustryMappingWorkbook data, String sha256, String label, String fileName, Long uploadedBy);

    /** 해당 이력의 검증된 후보를 복원한다. 압력 자료와 활성 상태는 바꾸지 않는다. */
    void restoreMapping(long id);

    void activate(Map<String, Long> versions);

    List<CompanyTable> tables();

    Optional<CompanyTableVersion> tableVersion(CompanyTableKind kind, long id);

    /** 실제 활성 자료만 처음 덮어쓰기 전에 보존한다. 이미 지난 버전은 추측해 채우지 않는다. */
    void checkpointActiveTables();

    /** 선택 시트 승계와 공시 저장까지 끝난 실제 유효 자료를 해당 적용 회차에 기록한다. */
    void sealTables(Map<String, Long> versions);

    Map<String, Long> knownWorkbook(String sha256, Set<String> kinds);

    boolean seenWorkbook(String sha256);

    void describeTables(Map<String, Long> versions, String label, String fileName, Long uploadedBy);

    void restoreTable(CompanyTableKind kind, long id);

    void recordWorkbookUpload(long memberId, String fileName, long size, boolean saved, Integer rows, String message);

    Map<String, Long> activeVersionIds();
}
