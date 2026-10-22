package kr.terre.domain.reference.model;

import java.util.List;
import java.util.Map;
import kr.terre.domain.reference.model.CompanyWorkbookData.Activity;
import kr.terre.domain.reference.model.CompanyWorkbookData.Industry;
import kr.terre.domain.reference.model.CompanyWorkbookData.Issue;
import kr.terre.domain.reference.model.CompanyWorkbookData.Rules;
import kr.terre.domain.reference.model.CompanyWorkbookData.Source;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompanyWorkbookValidatorTest {
    private static final Source INDUSTRY = new Source("02_시험", 2, Map.of("ksic11_code", 1, "ksic11_name_ko", 2, "P01", 3));
    private static final Source ISSUE = new Source("06_시험", 2, Map.of("issue_id", 1, "issue_name_ko", 2, "linked_pressure_ids", 3));
    private static final Source ACTIVITY = new Source("06_시험", 2, Map.of("issue_id", 1, "activity_id", 5, "activity_name_ko", 7));

    private Industry industry(String name, Map<String, String> levels) {
        return new Industry("01110", name, null, null, null, null, null, null, levels, INDUSTRY);
    }

    private Issue issue(String name, List<String> pressures) {
        return new Issue("I01", name, pressures, null, 1, ISSUE);
    }

    private Activity activity(String issue) {
        return new Activity("A01", issue, "시험 그룹", "시험 활동", null, null, null, null, null, null, null, ACTIVITY);
    }

    private WorkbookValidationResult read(List<Industry> industries, List<Issue> issues, List<Activity> activities) {
        var data = new CompanyWorkbookData(null, null, List.of(), industries, List.of(), List.of(), issues,
                activities, List.of(), Rules.empty());
        return new WorkbookValidationResult(data, Map.of("06_시험", activities.size()), List.of(), List.of());
    }

    @Test
    void 업종과_활동_중복을_원본_칸으로_알린다() {
        var industry = industry("시험 업종", Map.of("P01", "M"));
        var activity = activity("I01");
        var result = CompanyWorkbookValidator.validate(read(List.of(industry, industry),
                List.of(issue("시험 이슈", List.of("P01"))), List.of(activity, activity)));
        assertThat(result.ok()).isFalse();
        assertThat(result.errors()).filteredOn(e -> e.code().equals("DUPLICATE_VALUE"))
                .extracting(WorkbookValidationError::location).containsExactly("02_시험!A2 (ksic11_code)", "06_시험!E2 (activity_id)");
    }

    @Test
    void 필수값과_압력수준과_연결코드를_함께_검증한다() {
        var result = CompanyWorkbookValidator.validate(read(List.of(industry("", Map.of("P01", ""))),
                List.of(issue("시험 이슈", List.of("P99"))), List.of(activity("I99"))));
        assertThat(result.errors()).extracting(WorkbookValidationError::code)
                .contains("REQUIRED_VALUE", "INVALID_VALUE", "UNKNOWN_REFERENCE");
        assertThat(result.errors()).allMatch(e -> e.column() > 0 && e.row() == 2);
    }

    @Test
    void 동일_이슈는_합치고_서로_다른_설명은_오류다() {
        var industry = industry("시험 업종", Map.of("P01", "M"));
        var issue = issue("시험 이슈", List.of("P01"));
        var valid = CompanyWorkbookValidator.validate(read(List.of(industry), List.of(issue, issue), List.of(activity("I01"))));
        assertThat(valid.ok()).isTrue();
        assertThat(valid.data().issues()).hasSize(1);
        var invalid = CompanyWorkbookValidator.validate(read(List.of(industry),
                List.of(issue, issue("다른 시험 이슈", List.of("P01"))), List.of(activity("I01"))));
        assertThat(invalid.errors()).anyMatch(e -> e.code().equals("INCONSISTENT_ISSUE"));
    }

    @Test
    void 칸_주소는_Z_뒤의_열과_시트_단위_오류도_표현한다() {
        assertThat(new WorkbookValidationError("02_시험", 12, 27, "시험 열", "INVALID_VALUE", "시험").location())
                .isEqualTo("02_시험!AA12 (시험 열)");
        assertThat(new WorkbookValidationError("02_", 0, 0, "", "MISSING_SHEET", "시험").location()).isEqualTo("02_");
    }

    @Test
    void 읽은_결과의_자료와_중첩_규칙을_밖에서_변경할_수_없다() {
        var result = read(List.of(industry("시험", Map.of("P01", "M"))), List.of(), List.of());
        assertThatThrownBy(() -> result.data().industries().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.rowCounts().clear()).isInstanceOf(UnsupportedOperationException.class);
        var rules = new Rules(Map.of("M", 3), Map.of("HIGH", 3), Map.of("M", Map.of("HIGH", "FIRST")));
        assertThatThrownBy(() -> rules.matrix().get("M").clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}
