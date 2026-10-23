package kr.terre.domain.reference.model;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 엑셀에서 읽은 값. DB 적용 전에는 WorkbookValidationResult.ok()를 확인해야 한다. */
public record CompanyWorkbookData(
        String dataVersion, LocalDate refDate, List<Pressure> pressures, List<Industry> industries,
        List<Isic> isics, List<IndustryLink> industryLinks, List<EnergySource> energySources, List<Issue> issues,
        List<Activity> activities, List<Indicator> indicators, Rules rules) {

    public CompanyWorkbookData {
        pressures = List.copyOf(pressures);
        industries = List.copyOf(industries);
        isics = List.copyOf(isics);
        industryLinks = List.copyOf(industryLinks);
        energySources = List.copyOf(energySources);
        issues = List.copyOf(issues);
        activities = List.copyOf(activities);
        indicators = List.copyOf(indicators);
    }

    /** 열 위치를 함께 넘겨 업무 규칙 위반도 원본 칸으로 안내한다. POI 객체는 넘기지 않는다. */
    public record Source(String sheet, int row, Map<String, Integer> columns) {
        public Source {
            columns = Map.copyOf(columns);
        }

        public WorkbookValidationError problem(String column, String code, String message) {
            return new WorkbookValidationError(sheet, row, columns.getOrDefault(column, 0), column, code, message);
        }
    }

    public record Pressure(String code, String name, String encoreName, String driver, Source source) {}

    public record Industry(String code, String name, Integer encoreRows,
                           String energyMode, String energySource, String aggNote, Map<String, String> levels,
                           Source source) {
        public Industry {
            levels = Map.copyOf(levels);
        }
    }

    public record Isic(String code, String nameKo, String nameEn, Source source) {}

    public record IndustryLink(String ksicCode, String isicCode, String encoreMatch, String encoreRowId,
                               String version, LocalDate refDate, Source source) {}

    public record EnergySource(String code, String name, String encoreActivity, int sort, Map<String, String> levels,
                               Source source) {
        public EnergySource {
            levels = Map.copyOf(levels);
        }
    }

    public record Issue(String code, String name, List<String> pressureCodes, String locationNote, int sort,
                        Source source) {
        public Issue {
            pressureCodes = List.copyOf(pressureCodes);
        }
    }

    public record Activity(String code, String issueCode, String groupName, String name, String mitigationStep,
                           String ecosystem, String description, String difficulty, String expectedEffect,
                           String execAvailable, String basis, Source source) {}

    public record Indicator(String framework, String code, String name, String disclosureCode, String disclosureName,
                            String disclosureNameOrig, String summary, String leapStage, String evidenceClass,
                            String supplyChannel, String inputType, String mvpScope, String crosswalkTnfd,
                            String crosswalkEsrs, int sort, Source source) {}

    public record Rules(Map<String, Integer> levelScores, Map<String, Integer> locationScores,
                        Map<String, Map<String, String>> matrix) {
        public Rules {
            levelScores = Map.copyOf(levelScores);
            locationScores = Map.copyOf(locationScores);
            Map<String, Map<String, String>> copy = new LinkedHashMap<>();
            matrix.forEach((key, value) -> copy.put(key, Map.copyOf(value)));
            matrix = Map.copyOf(copy);
        }

        public static Rules empty() {
            return new Rules(Map.of(), Map.of(), Map.of());
        }
    }
}
