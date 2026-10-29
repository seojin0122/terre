package kr.terre.domain.reference.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import kr.terre.domain.reference.model.CompanyWorkbookData.Isic;
import kr.terre.domain.reference.model.CompanyWorkbookData.Source;

/** 셀을 읽는 방법과 분리한 대조표 업무 규칙. 원본 값은 오류 문구에 넣지 않는다. */
public final class CompanyWorkbookValidator {
    private static final Set<String> LEVELS = Set.of("VH", "H", "M", "L", "VL", "NA", "ND");
    private static final Set<String> PRESSURE_CODES = Set.of("P01", "P02", "P03", "P04", "P05", "P06", "P07",
            "P08", "P09", "P10", "P11", "P12", "P13");
    private CompanyWorkbookValidator() {}

    public static WorkbookValidationResult validate(WorkbookValidationResult read) {
        var errors = new ArrayList<>(read.errors());
        var data = read.data();
        Set<String> industries = new HashSet<>();
        for (var industry : data.industries()) {
            required(industry.code(), industry.source(), "ksic11_code", errors);
            required(industry.name(), industry.source(), "ksic11_name_ko", errors);
            if (industry.code() == null || !industry.code().matches("\\d{5}")) {
                errors.add(industry.source().problem("ksic11_code", "INVALID_VALUE", "업종 코드는 다섯 자리 숫자여야 합니다"));
            }
            unique(industry.code(), industries, industry.source(), "ksic11_code", errors);
            levels(industry.levels(), industry.source(), errors);
            if (industry.encoreRows() != null && industry.encoreRows() < 0) {
                errors.add(industry.source().problem("n_encore_rows", "INVALID_VALUE", "기준 활동 수는 0 이상이어야 합니다"));
            }
        }
        Set<String> energies = new HashSet<>();
        for (var energy : data.energySources()) {
            required(energy.code(), energy.source(), "energy_source_id", errors);
            required(energy.name(), energy.source(), "energy_source_ko", errors);
            unique(energy.code(), energies, energy.source(), "energy_source_id", errors);
            levels(energy.levels(), energy.source(), errors);
        }
        boolean hasEnergyTable = sheetName(read, "05") != null || !data.energySources().isEmpty();
        for (var industry : data.industries()) {
            if ("auto".equals(industry.energyMode())
                    && (industry.energySource() == null || industry.energySource().isBlank())) {
                required(industry.energySource(), industry.source(), "energy_source_id_auto", errors);
            } else if (hasEnergyTable && industry.energySource() != null && !energies.contains(industry.energySource())) {
                errors.add(industry.source().problem("energy_source_id_auto", "UNKNOWN_REFERENCE", "발전원 시트에 없는 코드입니다"));
            }
        }
        Set<String> pressures = new HashSet<>();
        for (var pressure : data.pressures()) {
            unique(pressure.code(), pressures, pressure.source(), "압력ID", errors);
            required(pressure.name(), pressure.source(), "압력유형(국문)", errors);
            pressureCode(pressure.code(), pressure.source(), "압력ID", errors);
        }
        String pressureSheet = sheetName(read, "01");
        if (pressureSheet == null && !data.pressures().isEmpty()) {
            pressureSheet = data.pressures().get(0).source().sheet();
        }
        if (pressureSheet != null && !pressures.containsAll(PRESSURE_CODES)) {
            errors.add(new WorkbookValidationError(pressureSheet, 0, 0, "압력ID", "INCOMPLETE_PRESSURES",
                    "압력표에 P01부터 P13까지 모두 있어야 합니다"));
        }
        var isics = validateMappings(data.isics(), data.industryLinks(), industries, errors, 4);
        Set<String> issueCodes = new HashSet<>();
        Map<String, CompanyWorkbookData.Issue> issues = new LinkedHashMap<>();
        for (var issue : data.issues()) {
            required(issue.code(), issue.source(), "issue_id", errors);
            required(issue.name(), issue.source(), "issue_name_ko", errors);
            issueCodes.add(issue.code());
            var previous = issues.putIfAbsent(issue.code(), issue);
            if (previous != null && (!previous.name().equals(issue.name()) || !previous.pressureCodes().equals(issue.pressureCodes()))) {
                errors.add(issue.source().problem("issue_id", "INCONSISTENT_ISSUE", "같은 이슈의 이름과 연결 압력이 서로 다릅니다"));
            }
            if (previous != null && !Objects.equals(previous.locationNote(), issue.locationNote())) {
                errors.add(issue.source().problem("location_trigger", "INCONSISTENT_ISSUE", "같은 이슈의 위치 조건 설명이 서로 다릅니다"));
            }
            if (issue.pressureCodes().isEmpty()) {
                errors.add(issue.source().problem("linked_pressure_ids", "REQUIRED_VALUE", "연결 압력 코드가 필요합니다"));
            }
            for (String pressure : issue.pressureCodes()) {
                pressureCode(pressure, issue.source(), "linked_pressure_ids", errors);
                if (pressureSheet != null && PRESSURE_CODES.contains(pressure) && !pressures.contains(pressure)) {
                    errors.add(issue.source().problem("linked_pressure_ids", "UNKNOWN_REFERENCE", "압력표에 없는 코드입니다"));
                }
            }
        }
        Set<String> activities = new HashSet<>();
        for (var activity : data.activities()) {
            required(activity.code(), activity.source(), "activity_id", errors);
            required(activity.name(), activity.source(), "activity_name_ko", errors);
            unique(activity.code(), activities, activity.source(), "activity_id", errors);
            if (!issueCodes.contains(activity.issueCode())) {
                errors.add(activity.source().problem("issue_id", "UNKNOWN_REFERENCE", "활동에 연결된 이슈가 없습니다"));
            }
        }
        Set<String> indicators = new HashSet<>();
        for (var indicator : data.indicators()) {
            required(indicator.code(), indicator.source(), "evidence_id", errors);
            required(indicator.name(), indicator.source(), "evidence_name_ko", errors);
            required(indicator.disclosureCode(), indicator.source(), "indicator_id", errors);
            unique(indicator.framework() + "|" + indicator.code(), indicators, indicator.source(), "evidence_id", errors);
            if (!Set.of("SECURED", "OBTAINABLE", "CORP_INPUT").contains(indicator.evidenceClass())) {
                errors.add(indicator.source().problem("evidence_class", "INVALID_VALUE", "허용된 근거 분류가 아닙니다"));
            }
        }
        var normalized = new CompanyWorkbookData(data.dataVersion(), data.refDate(), data.pressures(), data.industries(),
                isics, data.industryLinks(), data.energySources(), List.copyOf(issues.values()),
                data.activities(), data.indicators(), data.rules());
        return new WorkbookValidationResult(normalized, read.rowCounts(), errors.stream().distinct().toList(), read.warnings());
    }

    /** 두 확정 양식이 공유하는 국제 업종·연결 검증. 후보 중복 정리는 읽기 단계에서 끝나야 한다. */
    public static List<Isic> validateMappings(List<Isic> suppliedIsics,
            List<CompanyWorkbookData.IndustryLink> suppliedLinks, Set<String> industries,
            List<WorkbookValidationError> errors, int revision) {
        if (revision != 4 && revision != 5) throw new IllegalArgumentException("지원하는 국제 업종 차수를 확인하세요");
        String codeColumn = revision == 5 ? "isic5_code" : "isic4_code";
        String koColumn = revision == 5 ? "ksic11_name_ko" : "isic4_name_ko";
        String enColumn = revision == 5 ? "isic5_title_un" : "isic4_name_en";
        Map<String, Isic> isics = new LinkedHashMap<>();
        for (var isic : suppliedIsics) {
            if (revision == 5) {
                required(isic.nameEn(), isic.source(), enColumn, errors);
                if ("4711".equals(isic.code())) {
                    String approved = "Non-specialized retail sale with food, beverages or tobacco predominating";
                    String alternate = "Non-specialized retail sale, with food, beverages or tobacco predominating";
                    if (approved.equals(isic.nameEn()) || alternate.equals(isic.nameEn())) {
                        isic = new Isic(isic.code(), isic.nameKo(), approved, isic.source());
                    } else {
                        errors.add(isic.source().problem(enColumn, "INCONSISTENT_ISIC", "승인된 국제 업종 명칭을 확인하세요"));
                    }
                }
            }
            required(isic.code(), isic.source(), codeColumn, errors);
            isicCode(isic.code(), isic.source(), codeColumn, errors);
            maxLength(isic.nameKo(), 300, isic.source(), koColumn, errors);
            maxLength(isic.nameEn(), 500, isic.source(), enColumn, errors);
            var previous = isics.putIfAbsent(isic.code(), isic);
            if (previous != null) {
                String nameKo = mergeIsicName(previous.nameKo(), isic.nameKo(), isic.source(), koColumn, errors);
                String nameEn = mergeIsicName(previous.nameEn(), isic.nameEn(), isic.source(), enColumn, errors);
                isics.put(isic.code(), new Isic(isic.code(), nameKo, nameEn, previous.source()));
            }
        }
        Set<List<String>> links = new HashSet<>();
        for (var link : suppliedLinks) {
            required(link.ksicCode(), link.source(), "ksic11_code", errors);
            required(link.isicCode(), link.source(), codeColumn, errors);
            if (!industries.contains(link.ksicCode())) {
                errors.add(link.source().problem("ksic11_code", "UNKNOWN_REFERENCE", "업종 시트에 없는 코드입니다"));
            }
            isicCode(link.isicCode(), link.source(), codeColumn, errors);
            if (!isics.containsKey(link.isicCode())) {
                errors.add(link.source().problem(codeColumn, "UNKNOWN_REFERENCE", "국제 업종 목록에 없는 코드입니다"));
            }
            if (!links.add(List.of(Objects.toString(link.ksicCode(), ""), Objects.toString(link.isicCode(), "")))) {
                errors.add(link.source().problem(codeColumn, "DUPLICATE_VALUE", "같은 업종·국제 업종 연결이 두 번 나옵니다"));
            }
            maxLength(link.encoreMatch(), 20, link.source(), "encore_match", errors);
            maxLength(link.encoreRowId(), 40, link.source(), "encore_row_id", errors);
            maxLength(link.version(), 40, link.source(), "version", errors);
        }
        return List.copyOf(isics.values());
    }

    /** 발전원 시트를 생략하면 기존 활성 자료가 자동 발전원 참조를 모두 충족해야 한다. */
    public static void requireInheritedEnergySources(CompanyWorkbookData data,
                                                    Map<String, Set<String>> availablePressureCodes) {
        for (var industry : data.industries()) {
            if (!"auto".equals(industry.energyMode())) {
                continue;
            }
            String source = industry.energySource();
            if (source == null || source.isBlank()
                    || !availablePressureCodes.getOrDefault(source, Set.of()).containsAll(PRESSURE_CODES)) {
                throw new IllegalStateException("자동 발전원 참조를 승계할 기존 목록과 활성 버전의 압력 자료가 부족합니다");
            }
        }
    }

    private static String sheetName(WorkbookValidationResult read, String prefix) {
        return read.rowCounts().keySet().stream().filter(name -> name.startsWith(prefix + "_")).findFirst().orElse(null);
    }

    private static void required(String value, Source source, String column, List<WorkbookValidationError> errors) {
        if (value == null || value.isBlank()) {
            errors.add(source.problem(column, "REQUIRED_VALUE", "필수 값이 비어 있습니다"));
        }
    }

    private static void unique(String value, Set<String> seen, Source source, String column,
                               List<WorkbookValidationError> errors) {
        if (!seen.add(value)) {
            errors.add(source.problem(column, "DUPLICATE_VALUE", "같은 코드가 두 번 나옵니다"));
        }
    }

    private static void isicCode(String code, Source source, String column, List<WorkbookValidationError> errors) {
        if (code == null || !code.matches("\\d{4}") || "0000".equals(code)) {
            errors.add(source.problem(column, "INVALID_VALUE", "국제 업종 코드는 0이 아닌 네 자리 숫자여야 합니다"));
        }
    }

    private static String mergeIsicName(String previous, String current, Source source, String column,
                                        List<WorkbookValidationError> errors) {
        if (previous == null || previous.isBlank()) {
            return current;
        }
        if (current != null && !current.isBlank() && !previous.equals(current)) {
            errors.add(source.problem(column, "INCONSISTENT_ISIC", "같은 국제 업종 코드의 이름이 서로 다릅니다"));
        }
        return previous;
    }

    private static void maxLength(String value, int maximum, Source source, String column,
                                  List<WorkbookValidationError> errors) {
        if (value != null && value.codePointCount(0, value.length()) > maximum) {
            errors.add(source.problem(column, "INVALID_VALUE", "입력할 수 있는 최대 글자 수를 넘었습니다"));
        }
    }

    private static void levels(Map<String, String> levels, Source source, List<WorkbookValidationError> errors) {
        levels.forEach((column, value) -> {
            if (!LEVELS.contains(value)) {
                errors.add(source.problem(column, "INVALID_VALUE", "허용된 압력 수준이 아닙니다"));
            }
        });
    }

    private static void pressureCode(String code, Source source, String column, List<WorkbookValidationError> errors) {
        if (!PRESSURE_CODES.contains(code)) {
            errors.add(source.problem(column, "INVALID_VALUE", "압력 코드는 P01부터 P13까지 사용할 수 있습니다"));
        }
    }
}
