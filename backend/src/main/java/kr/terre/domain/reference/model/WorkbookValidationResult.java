package kr.terre.domain.reference.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record WorkbookValidationResult(CompanyWorkbookData data, Map<String, Integer> rowCounts,
                                       List<WorkbookValidationError> errors, List<WorkbookValidationError> warnings) {
    public WorkbookValidationResult {
        rowCounts = Collections.unmodifiableMap(new LinkedHashMap<>(rowCounts));
        errors = List.copyOf(errors);
        warnings = List.copyOf(warnings);
    }

    public boolean ok() {
        return errors.isEmpty() && !data.industries().isEmpty() && !data.issues().isEmpty();
    }
}
