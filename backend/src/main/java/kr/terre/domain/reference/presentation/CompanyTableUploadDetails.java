package kr.terre.domain.reference.presentation;

import java.util.List;
import java.util.Map;
import kr.terre.domain.reference.application.AdminCompanyTablesService.UploadResult;

public record CompanyTableUploadDetails(String dataVersion, String refDate, int pressures, int industries,
        int multiIsic, int energySources, int issues, int activities, List<String> errors, int errorCount,
        List<String> warnings, boolean ok, boolean applied, String label, List<String> moved, int indicators,
        Map<String, Long> indicatorsByFramework, Map<String, Long> versions, String fileSha256) {
    static CompanyTableUploadDetails from(UploadResult v) {
        return new CompanyTableUploadDetails(v.dataVersion(), v.refDate(), v.pressures(), v.industries(), v.multiIsic(),
                v.energySources(), v.issues(), v.activities(), v.errors(), v.errorCount(), v.warnings(), v.ok(),
                v.applied(), v.label(), v.moved(), v.indicators(), v.indicatorsByFramework(), v.versions(), v.fileSha256());
    }
}
