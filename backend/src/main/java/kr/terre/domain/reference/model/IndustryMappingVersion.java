package kr.terre.domain.reference.model;

import java.time.Instant;
import java.util.Map;

/** 기존 적용 이력에 저장한 ISIC5 연결 자료. 복원 스냅샷이 없는 옛 이력은 조회만 가능하다. */
public record IndustryMappingVersion(long id, String label, String fileName, String fileSha256,
        Instant uploadedAt, boolean active, Map<String, String> sources, int rowCount, int industryCount,
        int candidateCount, int autoMappedCount, int requiresActivityDetailCount, boolean canActivate) {
    public IndustryMappingVersion {
        sources = Map.copyOf(sources);
    }
}
