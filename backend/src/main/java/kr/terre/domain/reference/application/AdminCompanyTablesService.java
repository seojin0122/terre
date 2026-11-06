package kr.terre.domain.reference.application;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.reference.model.CompanyTable;
import kr.terre.domain.reference.model.CompanyTableKind;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import kr.terre.domain.reference.model.CompanyWorkbookFingerprint;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 80번의 파일 검증·적용과 107번의 적용 잠금을 관리자 버전 관리에 재사용한다. */
@Service
@RequiredArgsConstructor
public class AdminCompanyTablesService {
    public static final int MAX_BYTES = 10 * 1024 * 1024;
    private final ValidateCompanyWorkbookService validator;
    private final ApplyCompanyWorkbookService applyService;
    private final CompanyWorkbookApplyRepository repository;
    private final CompanyTableUploadHistory history;

    public record UploadResult(String dataVersion, String refDate, int pressures, int industries, int multiIsic,
            int energySources, int issues, int activities, List<String> errors, int errorCount, List<String> warnings,
            boolean ok, boolean applied, String label, List<String> moved, int indicators,
            Map<String, Long> indicatorsByFramework, Map<String, Long> versions, String fileSha256) {}

    @RequireRole(MemberRole.ADMIN)
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<CompanyTable> list(Actor actor) { return safe(repository::tables); }

    @RequireRole(MemberRole.ADMIN)
    public UploadResult upload(Actor actor, InputStream input, String fileName, long size, String label, boolean apply) {
        String name = fileName == null ? "" : fileName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        String requestedLabel = label == null || label.isBlank() ? null : label.trim();
        if (name.isBlank() || name.length() > 300 || name.chars().anyMatch(Character::isISOControl)
                || !name.toLowerCase(Locale.ROOT).endsWith(".xlsx") || input == null || size < 1 || size > MAX_BYTES
                || (requestedLabel != null && (requestedLabel.length() > 100 || requestedLabel.chars().anyMatch(Character::isISOControl))))
            throw new CustomException(ErrorCode.COMPANY_TABLE_INVALID);
        byte[] bytes;
        WorkbookValidationResult parsed;
        try {
            bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length < 1 || bytes.length > MAX_BYTES) throw new IllegalArgumentException();
            parsed = validator.validate(new ByteArrayInputStream(bytes));
        } catch (Exception e) {
            history.record(actor.memberId(), name, size, false, null, "대조표 파일을 읽지 못했습니다");
            throw new CustomException(ErrorCode.COMPANY_TABLE_INVALID);
        }
        var data = parsed.data();
        String appliedLabel = requestedLabel == null ? "컨설팅팀 대조표 "
                + (data.dataVersion() == null ? "버전 미표기" : data.dataVersion()) : requestedLabel;
        String sha = CompanyWorkbookFingerprint.sha256(bytes);
        Map<String, Long> versions = Map.of();
        if (apply && parsed.ok()) {
            String finalName = name;
            String finalLabel = appliedLabel;
            kr.terre.domain.reference.model.CompanyWorkbookApplyResult result;
            try { result = safe(() -> applyService.apply(parsed, sha, finalLabel, finalName, actor.memberId())); }
            catch (CustomException e) {
                history.record(actor.memberId(), name, bytes.length, false, null, "대조표 적용 실패: 이전 유효 기준 유지");
                throw e;
            }
            versions = result.versions();
            Long versionId = versions.get(CompanyTableKind.INDUSTRY_PRESSURE.name());
            if (versionId == null) throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
            appliedLabel = safe(() -> repository.tableVersion(CompanyTableKind.INDUSTRY_PRESSURE, versionId))
                    .orElseThrow(() -> new CustomException(ErrorCode.SERVICE_UNAVAILABLE)).label();
        }
        long multi = data.industryLinks().stream().collect(Collectors.groupingBy(link -> link.ksicCode(),
                Collectors.mapping(link -> link.isicCode(), Collectors.toSet()))).values().stream().filter(codes -> codes.size() > 1).count();
        var counts = data.indicators().stream().collect(Collectors.groupingBy(indicator -> indicator.framework(), TreeMap::new, Collectors.counting()));
        history.record(actor.memberId(), name, bytes.length, apply && parsed.ok(), parsed.ok() ? data.industries().size() : null,
                parsed.ok() ? (apply ? "대조표 적용" : "대조표 확인만: 적용 안 함") : "대조표 검증 오류 " + parsed.errors().size() + "건");
        return new UploadResult(data.dataVersion(), data.refDate() == null ? null : data.refDate().toString(),
                data.pressures().size(), data.industries().size(), Math.toIntExact(multi), data.energySources().size(),
                data.issues().size(), data.activities().size(), parsed.errors().stream().limit(100)
                        .map(error -> error.location() + " 종류=" + error.code()).toList(), parsed.errors().size(),
                parsed.warnings().stream().limit(100).map(error -> error.location() + " 종류=" + error.code()).toList(),
                parsed.ok(), apply && parsed.ok(), appliedLabel, List.of(), data.indicators().size(), counts, versions, sha);
    }

    @RequireRole(MemberRole.ADMIN)
    @Transactional
    public long activate(Actor actor, String name, long id) {
        CompanyTableKind kind;
        try { kind = CompanyTableKind.valueOf(name); }
        catch (IllegalArgumentException | NullPointerException e) { throw new CustomException(ErrorCode.COMPANY_TABLE_NOT_FOUND); }
        if (!kind.restorable()) throw new CustomException(ErrorCode.COMPANY_TABLE_REUPLOAD_REQUIRED);
        return safe(() -> {
            repository.lock();
            var version = repository.tableVersion(kind, id).orElseThrow(() -> new CustomException(ErrorCode.COMPANY_TABLE_NOT_FOUND));
            if (version.active()) return version.id();
            if (!version.canActivate()) throw new CustomException(ErrorCode.COMPANY_TABLE_CONFLICT);
            repository.checkpointActiveTables();
            repository.restoreTable(kind, id);
            repository.activate(Map.of(kind.name(), id));
            return id;
        });
    }

    private static <T> T safe(Supplier<T> operation) {
        try { return operation.get(); }
        catch (CustomException e) { throw e; }
        catch (IllegalStateException | IllegalArgumentException e) { throw new CustomException(ErrorCode.COMPANY_TABLE_CONFLICT); }
        catch (RuntimeException e) { throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
    }
}
