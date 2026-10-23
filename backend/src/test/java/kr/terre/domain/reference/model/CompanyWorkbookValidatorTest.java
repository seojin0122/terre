package kr.terre.domain.reference.model;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import kr.terre.domain.reference.model.CompanyWorkbookData.Activity;
import kr.terre.domain.reference.model.CompanyWorkbookData.EnergySource;
import kr.terre.domain.reference.model.CompanyWorkbookData.Industry;
import kr.terre.domain.reference.model.CompanyWorkbookData.IndustryLink;
import kr.terre.domain.reference.model.CompanyWorkbookData.Isic;
import kr.terre.domain.reference.model.CompanyWorkbookData.Issue;
import kr.terre.domain.reference.model.CompanyWorkbookData.Pressure;
import kr.terre.domain.reference.model.CompanyWorkbookData.Rules;
import kr.terre.domain.reference.model.CompanyWorkbookData.Source;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompanyWorkbookValidatorTest {
    private static final Source INDUSTRY = new Source("02_시험", 2, Map.of("ksic11_code", 1, "ksic11_name_ko", 2, "P01", 3));
    private static final Source ISSUE = new Source("06_시험", 2, Map.of("issue_id", 1, "issue_name_ko", 2, "linked_pressure_ids", 3));
    private static final Source ACTIVITY = new Source("06_시험", 2, Map.of("issue_id", 1, "activity_id", 5, "activity_name_ko", 7));

    private Industry industry(String name, Map<String, String> levels) {
        return new Industry("01110", name, null, null, null, null, levels, INDUSTRY);
    }

    private Issue issue(String name, List<String> pressures) {
        return new Issue("I01", name, pressures, null, 1, ISSUE);
    }

    private Activity activity(String issue) {
        return new Activity("A01", issue, "시험 그룹", "시험 활동", null, null, null, null, null, null, null, ACTIVITY);
    }

    private WorkbookValidationResult read(List<Industry> industries, List<Issue> issues, List<Activity> activities) {
        var data = new CompanyWorkbookData(null, null, List.of(), industries, List.of(), List.of(), List.of(), issues,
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

    @Test
    void 압력표가_있으면_전체_정의와_실제_참조_대상을_검사한다() {
        var source = new Source("01_시험", 3, Map.of("압력ID", 1, "압력유형(국문)", 2));
        var data = new CompanyWorkbookData(null, null, List.of(new Pressure("P01", "시험 압력", null, null, source)),
                List.of(industry("시험", Map.of())), List.of(), List.of(), List.of(),
                List.of(issue("시험", List.of("P02"))), List.of(activity("I01")), List.of(), Rules.empty());
        var result = CompanyWorkbookValidator.validate(new WorkbookValidationResult(data,
                Map.of("01_시험", 1), List.of(), List.of()));
        assertThat(result.ok()).isFalse();
        assertThat(result.errors()).anyMatch(error -> error.code().equals("INCOMPLETE_PRESSURES"));
        assertThat(result.errors()).anyMatch(error -> error.code().equals("UNKNOWN_REFERENCE")
                && error.location().equals("06_시험!C2 (linked_pressure_ids)"));
    }

    @Test
    void 발전원_표가_존재하면_빈_대상_목록도_참조_오류다() {
        var source = new Source("02_시험", 2, Map.of("energy_source_id_auto", 4));
        var industry = new Industry("01110", "시험", null, "auto", "E01", null, Map.of(), source);
        var read = read(List.of(industry), List.of(issue("시험", List.of("P01"))), List.of(activity("I01")));
        var result = CompanyWorkbookValidator.validate(new WorkbookValidationResult(read.data(),
                Map.of("05_시험", 0), List.of(), List.of()));
        assertThat(result.ok()).isFalse();
        assertThat(result.errors()).singleElement().satisfies(error -> {
            assertThat(error.code()).isEqualTo("UNKNOWN_REFERENCE");
            assertThat(error.location()).isEqualTo("02_시험!D2 (energy_source_id_auto)");
        });
        assertThat(CompanyWorkbookValidator.validate(read).ok()).isTrue();
    }

    @ParameterizedTest
    @MethodSource("blankAutoSources")
    void 자동_발전원_코드는_발전원_시트_유무와_관계없이_필수다(String code, boolean provided) {
        var result = CompanyWorkbookValidator.validate(energyInput("auto", code, provided));

        assertThat(result.ok()).isFalse();
        assertThat(result.errors()).singleElement().satisfies(error -> {
            assertThat(error.code()).isEqualTo("REQUIRED_VALUE");
            assertThat(error.location()).isEqualTo("02_시험!D2 (energy_source_id_auto)");
            assertThat(error.message()).isEqualTo("필수 값이 비어 있습니다");
        });
    }

    static Stream<Arguments> blankAutoSources() {
        return Stream.of(true, false).flatMap(provided -> Stream.of(null, "", " \t ")
                .map(code -> Arguments.of(code, provided)));
    }

    @Test
    void 제공한_발전원_목록의_정상_자동_코드는_허용한다() {
        assertThat(CompanyWorkbookValidator.validate(energyInput("auto", "E01", true)).ok()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"select", "none"})
    void 자동_방식이_아니면_자동_발전원_코드는_필수가_아니다(String mode) {
        assertThat(CompanyWorkbookValidator.validate(energyInput(mode, null, true)).ok()).isTrue();
    }

    private WorkbookValidationResult energyInput(String mode, String code, boolean provided) {
        var source = new Source("02_시험", 2, Map.of("energy_source_id_auto", 4));
        var industry = new Industry("01110", "시험", null, mode, code, null, Map.of(), source);
        var energies = provided
                ? List.of(new EnergySource("E01", "시험 발전원", null, 0, Map.of(), source))
                : List.<EnergySource>of();
        var data = new CompanyWorkbookData(null, null, List.of(), List.of(industry), List.of(), List.of(), energies,
                List.of(issue("시험 이슈", List.of("P01"))), List.of(), List.of(), Rules.empty());
        return new WorkbookValidationResult(data, provided ? Map.of("05_시험", 1) : Map.of(), List.of(), List.of());
    }

    @Test
    void 업종별_복수_국제업종은_허용하되_동일한_연결쌍은_중복이다() {
        var source = new Source("04_시험", 4, Map.of("isic4_code", 2));
        var links = List.of(new IndustryLink("01110", "0111", null, null, null, null, source),
                new IndustryLink("01110", "0112", null, null, null, null, source),
                new IndustryLink("01110", "0111", null, null, null, null, source));
        var data = new CompanyWorkbookData(null, null, List.of(), List.of(industry("시험", Map.of())),
                List.of(new Isic("0111", null, null, source), new Isic("0112", null, null, source)), links,
                List.of(), List.of(issue("시험", List.of("P01"))), List.of(activity("I01")), List.of(), Rules.empty());
        var result = CompanyWorkbookValidator.validate(new WorkbookValidationResult(data, Map.of(), List.of(), List.of()));
        assertThat(result.errors()).singleElement().satisfies(error -> {
            assertThat(error.code()).isEqualTo("DUPLICATE_VALUE");
            assertThat(error.location()).isEqualTo("04_시험!B4 (isic4_code)");
        });
    }

    @Test
    void 같은_이슈의_위치설명도_일치해야_합칠_수_있다() {
        var first = issue("시험", List.of("P01"));
        var source = new Source("06_시험", 3, Map.of("location_trigger", 4));
        var second = new Issue(first.code(), first.name(), first.pressureCodes(), "출력금지_시험조건", 1, source);
        var result = CompanyWorkbookValidator.validate(read(List.of(industry("시험", Map.of())),
                List.of(first, second), List.of(activity("I01"))));
        assertThat(result.ok()).isFalse();
        assertThat(result.errors()).singleElement().satisfies(error -> {
            assertThat(error.code()).isEqualTo("INCONSISTENT_ISSUE");
            assertThat(error.location()).isEqualTo("06_시험!D3 (location_trigger)");
            assertThat(error.message()).doesNotContain(second.locationNote());
        });
    }
}
