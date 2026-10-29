package kr.terre.domain.reference.presentation;

import java.util.List;
import kr.terre.domain.reference.application.AdminIndustryMappingService.UploadResult;

/** 미리보기는 전체 후보를 표시하되 적용 전 버전 번호를 만들어 내지 않는다. */
public record IndustryMappingUploadDetails(boolean valid, boolean applied, Long versionId, String label,
        String fileSha256, int rowCount, int industryCount, int candidateCount, int autoMappedCount,
        int requiresActivityDetailCount, List<String> errors, List<String> warnings, List<Preview> mappings) {
    public record Candidate(String code, String title) {}
    public record Preview(String code, String name, String edition, String status, String mappedCode,
            boolean requiresActivityDetail, List<Candidate> candidates) {}

    static IndustryMappingUploadDetails from(UploadResult value) {
        return new IndustryMappingUploadDetails(value.valid(), value.applied(), value.versionId(), value.label(),
                value.fileSha256(), value.rowCount(), value.industryCount(), value.candidateCount(),
                value.autoMappedCount(), value.requiresActivityDetailCount(), value.errors(), value.warnings(),
                value.mappings().stream().map(mapping -> new Preview(mapping.code(), mapping.name(), mapping.edition(),
                        mapping.status(), mapping.mappedCode(), mapping.requiresActivityDetail(), mapping.candidates().stream()
                                .map(candidate -> new Candidate(candidate.code(), candidate.title())).toList())).toList());
    }
}
