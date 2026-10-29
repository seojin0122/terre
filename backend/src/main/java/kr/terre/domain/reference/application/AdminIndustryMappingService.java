package kr.terre.domain.reference.application;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.reference.model.CompanyIndustryMappingReader;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import kr.terre.domain.reference.model.CompanyWorkbookFingerprint;
import kr.terre.domain.reference.model.IndustryMappingStatus;
import kr.terre.domain.reference.model.IndustryMappingVersion;
import kr.terre.domain.reference.model.IndustryMappingWorkbook;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 기존 파일 검증·적용 경로를 관리자 미리보기·적용·이력·활성화에 연결한다. */
@Service
@RequiredArgsConstructor
public class AdminIndustryMappingService {
    public static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final String DEFAULT_LABEL = "KSIC Rev.11–ISIC Rev.5 분류 연계";
    private final CompanyIndustryMappingReader reader;
    private final ApplyCompanyWorkbookService applyService;
    private final CompanyWorkbookApplyRepository repository;

    public record Candidate(String code, String title) {}
    public record Preview(String code, String name, String edition, String status, String mappedCode,
            boolean requiresActivityDetail, List<Candidate> candidates) {
        public Preview { candidates = List.copyOf(candidates); }
    }
    public record UploadResult(boolean valid, boolean applied, Long versionId, String label, String fileSha256,
            int rowCount, int industryCount, int candidateCount, int autoMappedCount, int requiresActivityDetailCount,
            List<String> errors, List<String> warnings, List<Preview> mappings) {
        public UploadResult {
            errors = List.copyOf(errors);
            warnings = List.copyOf(warnings);
            mappings = List.copyOf(mappings);
        }
    }

    @RequireRole(MemberRole.ADMIN)
    public UploadResult upload(Actor actor, InputStream input, String fileName, long size, String label, boolean apply) {
        requireAdmin(actor);
        String safeName = safeFileName(fileName);
        String safeLabel = label == null || label.isBlank() ? DEFAULT_LABEL : label.trim();
        if (safeLabel.length() > 200 || safeLabel.chars().anyMatch(Character::isISOControl)
                || size < 1 || size > MAX_BYTES || input == null) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_INVALID);
        }
        byte[] bytes;
        try {
            bytes = input.readNBytes(MAX_BYTES + 1);
        } catch (IOException | RuntimeException e) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_INVALID);
        }
        if (bytes.length < 1 || bytes.length > MAX_BYTES) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_INVALID);
        }
        IndustryMappingWorkbook parsed;
        try {
            parsed = reader.read(new ByteArrayInputStream(bytes)).validated();
        } catch (RuntimeException e) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_INVALID);
        }
        String sha = CompanyWorkbookFingerprint.sha256(bytes);
        List<String> errors = new ArrayList<>(parsed.errors().stream().limit(100)
                .map(error -> "행=" + error.row() + " 열=" + error.column() + " 종류=" + error.code()).toList());
        if (parsed.ok() && !safe(() -> repository.mappingIndustryCodes()).equals(parsed.industries().keySet())) {
            errors.add("현재 KSIC 업종 목록과 연계 파일의 전체 업종이 일치하지 않습니다");
        }
        List<Preview> previews = preview(parsed);
        Long versionId = null;
        boolean applied = false;
        if (apply && errors.isEmpty()) {
            String requestedLabel = safeLabel;
            var result = safe(() -> applyService.applyMapping(parsed, sha, requestedLabel, safeName, actor.memberId()));
            versionId = result.versions().get("INDUSTRY_MAPPING");
            // 관리자 응답은 요청한 버전의 적용 성공 여부다. 내부 결과의 실제 변경 여부와 구분한다.
            applied = versionId != null;
            if (versionId != null) {
                long selected = versionId;
                safeLabel = safe(() -> repository.mappingVersion(selected)).orElseThrow(
                        () -> new CustomException(ErrorCode.INDUSTRY_MAPPING_NOT_FOUND)).label();
            }
        }
        int autoCount = (int) previews.stream().filter(value -> value.status().equals("AUTO_MAPPED")).count();
        int reviewCount = (int) previews.stream().filter(value -> value.status().equals("REQUIRES_ACTIVITY_DETAIL")).count();
        return new UploadResult(errors.isEmpty(), applied, versionId, safeLabel, sha, parsed.paths().size(),
                parsed.industries().size(), parsed.links().size(), autoCount, reviewCount,
                errors, List.of(), previews);
    }

    @RequireRole(MemberRole.ADMIN)
    public List<IndustryMappingVersion> versions(Actor actor) {
        requireAdmin(actor);
        return safe(repository::mappingVersions);
    }

    @RequireRole(MemberRole.ADMIN)
    public IndustryMappingVersion activate(Actor actor, long id) {
        requireAdmin(actor);
        return safe(() -> applyService.activateMapping(id));
    }

    private static List<Preview> preview(IndustryMappingWorkbook parsed) {
        Map<String, String> titles = parsed.isics().stream().collect(Collectors.toMap(
                value -> value.code(), value -> value.nameEn() == null ? value.code() : value.nameEn(), (first, next) -> first));
        Map<String, Map<String, Candidate>> choices = new TreeMap<>();
        parsed.links().forEach(link -> choices.computeIfAbsent(link.ksicCode(), code -> new TreeMap<>())
                .putIfAbsent(link.isicCode(), new Candidate(link.isicCode(), titles.getOrDefault(link.isicCode(), link.isicCode()))));
        return parsed.industries().entrySet().stream().sorted(Map.Entry.comparingByKey()).map(industry -> {
            var candidates = List.copyOf(choices.getOrDefault(industry.getKey(), Map.of()).values());
            var status = IndustryMappingStatus.forCandidateCount(candidates.size());
            return new Preview(industry.getKey(), industry.getValue(), "ISIC Rev.5", status.name(),
                    status == IndustryMappingStatus.AUTO_MAPPED ? candidates.get(0).code() : null,
                    status == IndustryMappingStatus.REQUIRES_ACTIVITY_DETAIL, candidates);
        }).toList();
    }

    private static String safeFileName(String value) {
        if (value == null) throw new CustomException(ErrorCode.INDUSTRY_MAPPING_INVALID);
        String normalized = value.replace('\\', '/');
        String name = normalized.substring(normalized.lastIndexOf('/') + 1);
        if (name.isBlank() || name.length() > 300 || name.chars().anyMatch(Character::isISOControl)
                || !name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_INVALID);
        }
        return name;
    }

    private static void requireAdmin(Actor actor) {
        if (actor == null || actor.role() != MemberRole.ADMIN) throw new CustomException(ErrorCode.FORBIDDEN);
    }

    private static <T> T safe(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (CustomException e) {
            throw e;
        } catch (RuntimeException e) {
            // DB 예외·원본 값은 공통 예외 로그와 응답에 전달하지 않는다.
            throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }
}
