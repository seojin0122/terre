package kr.terre.domain.reference.presentation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import kr.terre.domain.reference.model.CompanyTable;

public record CompanyTableDetails(String kind, String name, long rows, List<Version> versions) {
    public record Version(long id, String label, String fileName, Instant uploadedAt, boolean active,
            String uploadedBy, String dataVersion, LocalDate refDate, long usedBy, String fileSha256, boolean canActivate) {}
    static CompanyTableDetails from(CompanyTable value) {
        return new CompanyTableDetails(value.kind().name(), value.kind().title(), value.rows(), value.versions().stream()
                .map(v -> new Version(v.id(), v.label(), v.fileName(), v.uploadedAt(), v.active(), v.uploadedBy(),
                        v.dataVersion(), v.refDate(), v.usedBy(), v.fileSha256(), v.canActivate())).toList());
    }
}
