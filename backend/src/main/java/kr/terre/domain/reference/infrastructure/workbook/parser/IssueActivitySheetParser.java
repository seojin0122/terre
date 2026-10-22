package kr.terre.domain.reference.infrastructure.workbook.parser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.reference.infrastructure.workbook.WorkbookTable;
import kr.terre.domain.reference.model.CompanyWorkbookData.Activity;
import kr.terre.domain.reference.model.CompanyWorkbookData.Issue;

public final class IssueActivitySheetParser {
    public record Result(List<Issue> issues, List<Activity> activities) {}

    public Result parse(WorkbookTable table) {
        if (table == null || !table.require("issue_id", "issue_name_ko", "linked_pressure_ids", "activity_id", "activity_name_ko")) {
            return new Result(List.of(), List.of());
        }
        List<Issue> issues = new ArrayList<>();
        Map<String, Integer> sorts = new LinkedHashMap<>();
        List<Activity> activities = new ArrayList<>();
        String location = table.starting("location_trigger");
        String available = table.starting("exec_available");
        for (var row : table.rows()) {
            String issueCode = table.get(row, "issue_id");
            List<String> pressures = Arrays.stream(table.get(row, "linked_pressure_ids").split("[,;\\s]+"))
                    .filter(value -> !value.isEmpty()).toList();
            var issue = new Issue(issueCode, table.get(row, "issue_name_ko"), pressures,
                    table.optional(row, location), sorts.computeIfAbsent(issueCode, key -> sorts.size() + 1), table.source(row));
            issues.add(issue);
            activities.add(new Activity(table.get(row, "activity_id"), issueCode, table.get(row, "activity_group"),
                    table.get(row, "activity_name_ko"), table.optional(row, "mitigation_step"),
                    table.optional(row, "ecosystem_ko"), table.optional(row, "description_ko"),
                    table.optional(row, "difficulty"), table.optional(row, "expected_effect"),
                    table.optional(row, available), table.optional(row, "basis"), table.source(row)));
        }
        return new Result(List.copyOf(issues), List.copyOf(activities));
    }
}
