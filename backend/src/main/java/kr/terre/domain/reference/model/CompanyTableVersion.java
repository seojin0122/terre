package kr.terre.domain.reference.model;

import java.time.Instant;
import java.time.LocalDate;

/** 복원 가능 여부와 실제 진단에서 사용한 횟수를 포함한 적용 이력. */
public record CompanyTableVersion(long id, String label, String fileName, Instant uploadedAt,
        boolean active, String uploadedBy, String dataVersion, LocalDate refDate, long usedBy,
        String fileSha256, boolean canActivate) {}
