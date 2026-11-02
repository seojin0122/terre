package kr.terre.domain.reference.application;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import kr.terre.domain.disclosure.application.ApplyDisclosureCatalogService;
import kr.terre.domain.disclosure.application.DisclosureIndicatorInput;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import kr.terre.domain.reference.model.CompanyWorkbookApplyResult;
import kr.terre.domain.reference.model.CompanyWorkbookValidator;
import kr.terre.domain.reference.model.CompanyTableKind;
import kr.terre.domain.reference.model.IndustryMappingWorkbook;
import kr.terre.domain.reference.model.IndustryMappingVersion;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 현재 대조표를 초안으로 적용한다. 모든 표의 저장과 활성화가 같은 트랜잭션에 참여한다. */
@Service
@RequiredArgsConstructor
public class ApplyCompanyWorkbookService {
    private static final String INDUSTRY = "INDUSTRY_PRESSURE";
    private static final String ACTIVITY = "ISSUE_ACTIVITY";
    private static final String INDICATOR = "FRAMEWORK_INDICATOR";
    private final CompanyWorkbookApplyRepository repository;
    private final ApplyDisclosureCatalogService disclosure;

    /** 공식 매핑은 동일한 저장 경계에서 목록·연결만 바꾸고 기존 계산 자료는 유지한다. */
    @Transactional
    public CompanyWorkbookApplyResult applyMapping(IndustryMappingWorkbook input, String sha256) {
        return applyMapping(input, sha256, "KSIC Rev.11–ISIC Rev.5 분류 연계", null, null, false);
    }

    @Transactional
    public CompanyWorkbookApplyResult applyMapping(IndustryMappingWorkbook input, String sha256,
            String label, String fileName) {
        return applyMapping(input, sha256, label, fileName, null, false);
    }

    @Transactional
    public CompanyWorkbookApplyResult applyMapping(IndustryMappingWorkbook input, String sha256,
            String label, String fileName, Long uploadedBy) {
        return applyMapping(input, sha256, label, fileName, uploadedBy, false);
    }

    /** 재기동은 이미 본 파일을 다시 선택하지 않아 관리자가 활성화한 다른 버전을 보존한다. */
    @Transactional
    public CompanyWorkbookApplyResult bootstrapMapping(IndustryMappingWorkbook input, String sha256) {
        return applyMapping(input, sha256, "KSIC Rev.11–ISIC Rev.5 분류 연계", null, null, true);
    }

    private CompanyWorkbookApplyResult applyMapping(IndustryMappingWorkbook input, String sha256,
            String label, String fileName, Long uploadedBy, boolean bootstrap) {
        var validation = input.validated();
        if (!validation.ok()) {
            return new CompanyWorkbookApplyResult(false, Map.of(), validation.rowCounts());
        }
        if (sha256 == null || !sha256.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("대조표 파일 지문 형식이 올바르지 않습니다");
        }
        if (validation.industries().isEmpty() || validation.links().isEmpty()) {
            throw new IllegalArgumentException("공식 매핑의 업종과 후보가 비어 있습니다");
        }
        repository.lock();
        if (bootstrap) {
            var seen = repository.mappingVersions().stream().filter(version -> sha256.equals(version.fileSha256())).findFirst();
            if (seen.isPresent()) {
                return new CompanyWorkbookApplyResult(false, Map.of("INDUSTRY_MAPPING", seen.get().id()), validation.rowCounts());
            }
        }
        if (!repository.mappingIndustryCodes().equals(validation.industries().keySet())) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_CONFLICT);
        }
        var known = repository.mappingVersionBySha(sha256);
        if (known.isPresent()) {
            var version = known.get();
            if (version.active()) {
                return new CompanyWorkbookApplyResult(false, Map.of("INDUSTRY_MAPPING", version.id()), validation.rowCounts());
            }
            restoreMapping(version);
            return new CompanyWorkbookApplyResult(true, Map.of("INDUSTRY_MAPPING", version.id()), validation.rowCounts());
        }
        long applied;
        try {
            applied = repository.saveMapping(validation, sha256, label, fileName, uploadedBy);
            repository.activate(Map.of("INDUSTRY_MAPPING", applied));
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_CONFLICT);
        }
        // 매핑만 활성화한다. 기존 압력·활동·공시 버전의 활성 상태는 전환하지 않는다.
        return new CompanyWorkbookApplyResult(true, Map.of("INDUSTRY_MAPPING", applied), validation.rowCounts());
    }

    @Transactional
    public IndustryMappingVersion activateMapping(long id) {
        repository.lock();
        var version = repository.mappingVersion(id)
                .orElseThrow(() -> new CustomException(ErrorCode.INDUSTRY_MAPPING_NOT_FOUND));
        if (!version.canActivate()) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_CONFLICT);
        }
        if (!version.active()) {
            restoreMapping(version);
        }
        return repository.mappingVersion(id)
                .orElseThrow(() -> new CustomException(ErrorCode.INDUSTRY_MAPPING_NOT_FOUND));
    }

    private void restoreMapping(IndustryMappingVersion version) {
        if (!version.canActivate()) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_CONFLICT);
        }
        try {
            repository.restoreMapping(version.id());
            repository.activate(Map.of("INDUSTRY_MAPPING", version.id()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_CONFLICT);
        }
    }

    @Transactional
    public CompanyWorkbookApplyResult apply(WorkbookValidationResult input, String sha256) {
        return applyWorkbook(input, sha256, false, null, null, null);
    }

    @Transactional
    public CompanyWorkbookApplyResult apply(WorkbookValidationResult input, String sha256,
            String label, String fileName, Long uploadedBy) {
        return applyWorkbook(input, sha256, false, label, fileName, uploadedBy);
    }

    /** 이미 읽은 파일이 재시작 때 관리자의 버전 선택을 덮어쓰지 않게 한다. */
    @Transactional
    public CompanyWorkbookApplyResult bootstrap(WorkbookValidationResult input, String sha256) {
        return applyWorkbook(input, sha256, true, null, null, null);
    }

    private CompanyWorkbookApplyResult applyWorkbook(WorkbookValidationResult input, String sha256,
            boolean bootstrap, String label, String fileName, Long uploadedBy) {
        var validation = CompanyWorkbookValidator.validate(input);
        if (!validation.ok()) {
            return new CompanyWorkbookApplyResult(false, Map.of(), validation.rowCounts());
        }
        if (sha256 == null || !sha256.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("대조표 파일 지문 형식이 올바르지 않습니다");
        }
        var data = validation.data();
        Set<String> kinds = new LinkedHashSet<>(Set.of(INDUSTRY, ACTIVITY));
        if (!data.indicators().isEmpty()) {
            kinds.add(INDICATOR);
        }
        repository.lock();
        if (bootstrap && repository.seenWorkbook(sha256)) {
            return new CompanyWorkbookApplyResult(false, Map.of(), validation.rowCounts());
        }
        if (repository.isCurrent(sha256, kinds)) {
            var selected = label == null ? Map.<String, Long>of() : repository.activeVersionIds().entrySet().stream()
                    .filter(entry -> kinds.contains(entry.getKey())).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
            return new CompanyWorkbookApplyResult(false, selected, validation.rowCounts());
        }
        var known = repository.knownWorkbook(sha256, kinds);
        if (!known.isEmpty()) {
            repository.checkpointActiveTables();
            for (var kind : CompanyTableKind.values()) {
                if (kind.restorable() && known.containsKey(kind.name())) repository.restoreTable(kind, known.get(kind.name()));
            }
            applyIndicators(data);
            repository.activate(known);
            return new CompanyWorkbookApplyResult(true, known, validation.rowCounts());
        }
        // 읽기에서 선택 시트여도 처음 DB를 준비할 때 필요한 규칙·지표는 갖춰야 한다.
        var rules = data.rules();
        if ((rules.levelScores().isEmpty() || rules.locationScores().isEmpty() || rules.matrix().isEmpty())
                && !repository.hasActive(INDUSTRY)) {
            throw new IllegalStateException("최초 적용에는 압력·위치 점수와 판정 매트릭스가 필요합니다");
        }
        if (data.indicators().isEmpty() && !repository.hasActive(INDICATOR)) {
            throw new IllegalStateException("최초 적용에는 공시 지표가 필요합니다");
        }
        Set<String> sheets = validation.rowCounts().keySet().stream()
                .filter(name -> name.matches("(?:01|02|04|05|06|07)_.*"))
                .map(name -> name.substring(0, 2)).collect(Collectors.toUnmodifiableSet());
        if (!sheets.contains("05") || data.energySources().isEmpty()) {
            CompanyWorkbookValidator.requireInheritedEnergySources(data, repository.activeEnergyPressureCodes());
        }
        repository.checkpointActiveTables();
        var versions = repository.save(data, sha256, sheets);
        applyIndicators(data);
        repository.sealTables(versions);
        if (label != null) repository.describeTables(versions, label, fileName, uploadedBy);
        repository.activate(versions);
        return new CompanyWorkbookApplyResult(true, versions, validation.rowCounts());
    }

    private void applyIndicators(kr.terre.domain.reference.model.CompanyWorkbookData data) {
        var indicators = data.indicators().stream().map(i -> new DisclosureIndicatorInput(
                i.framework(), i.code(), i.name(), i.disclosureCode(), i.disclosureName(),
                i.disclosureNameOrig(), i.summary(), i.leapStage(), i.evidenceClass(),
                i.supplyChannel(), i.inputType(), i.mvpScope(), i.crosswalkTnfd(), i.crosswalkEsrs(), i.sort())).toList();
        if (disclosure.apply(indicators, "회사 대조표(초안)", data.dataVersion(), data.refDate()) != indicators.size()) {
            throw new IllegalStateException("공시 지표 적용 건수가 일치하지 않습니다");
        }
    }
}
