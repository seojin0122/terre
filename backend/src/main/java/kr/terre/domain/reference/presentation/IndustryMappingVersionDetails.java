package kr.terre.domain.reference.presentation;

import java.time.Instant;
import java.util.Map;
import kr.terre.domain.reference.model.IndustryMappingVersion;

/** 원본 내용 대신 버전 정체성·출처·검증 수와 복원 가능 여부를 제공한다. */
public record IndustryMappingVersionDetails(long id, String label, String fileName, String fileSha256,
        Instant uploadedAt, boolean active, Map<String, String> sources, int rowCount, int industryCount,
        int candidateCount, int autoMappedCount, int requiresActivityDetailCount, boolean canActivate) {
    static IndustryMappingVersionDetails from(IndustryMappingVersion value) {
        return new IndustryMappingVersionDetails(value.id(), value.label(), value.fileName(), value.fileSha256(),
                value.uploadedAt(), value.active(), value.sources(), value.rowCount(), value.industryCount(),
                value.candidateCount(), value.autoMappedCount(), value.requiresActivityDetailCount(), value.canActivate());
    }
}
