package kr.terre.domain.reference.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 공식 연계 파일에서 읽은 고유 후보와 원본 경로. 압력·발전원 값을 포함하지 않는다. */
public record IndustryMappingWorkbook(List<CompanyWorkbookData.Isic> isics,
        List<CompanyWorkbookData.IndustryLink> links, Map<String, String> industries,
        List<MappingPath> paths, Map<String, Integer> rowCounts, List<WorkbookValidationError> errors) {
    public IndustryMappingWorkbook {
        isics = List.copyOf(isics);
        links = List.copyOf(links);
        industries = Map.copyOf(industries);
        paths = List.copyOf(paths);
        rowCounts = Map.copyOf(rowCounts);
        errors = List.copyOf(errors);
    }

    public boolean ok() {
        return errors.isEmpty();
    }

    /** 적용 서비스의 직접 호출도 읽기 단계와 같은 후보·참조 무결성을 만족해야 한다. */
    public IndustryMappingWorkbook validated() {
        var problems = new ArrayList<>(errors);
        var normalized = CompanyWorkbookValidator.validateMappings(isics, links, industries.keySet(), problems, 5);
        industries.forEach((code, name) -> {
            if (!code.matches("[0-9]{5}") || name.isBlank() || name.codePointCount(0, name.length()) > 300) {
                problems.add(problem("INVALID_VALUE", "업종 코드와 명칭 형식을 확인하세요"));
            }
        });
        Set<String> linked = new HashSet<>();
        Set<String> linkedIsics = new HashSet<>();
        Set<List<String>> pairs = new HashSet<>();
        links.forEach(link -> {
            linked.add(link.ksicCode());
            linkedIsics.add(link.isicCode());
            if (link.ksicCode() != null && link.isicCode() != null) pairs.add(List.of(link.ksicCode(), link.isicCode()));
            if (link.encoreMatch() != null || link.encoreRowId() != null || link.version() != null || link.refDate() != null) {
                problems.add(link.source().problem("isic5_code", "UNSUPPORTED_METADATA",
                        "새 국제 업종 연결에 기존 압력·ENCORE 대응 정보를 복사할 수 없습니다"));
            }
        });
        if (industries.isEmpty() || !linked.equals(industries.keySet())) {
            problems.add(problem("UNMAPPED", "모든 업종에 국제 업종 후보가 한 개 이상 있어야 합니다"));
        }
        Set<String> declaredIsics = new HashSet<>();
        normalized.forEach(isic -> declaredIsics.add(isic.code()));
        if (!declaredIsics.equals(linkedIsics)) problems.add(problem("CANDIDATE_MISMATCH", "국제 업종 목록과 연결 후보가 일치하지 않습니다"));
        Set<List<String>> seen = new HashSet<>();
        Set<List<String>> pathPairs = new HashSet<>();
        for (MappingPath path : paths) {
            if (path.ksicCode() == null || !path.ksicCode().matches("[0-9]{5}")
                    || path.isic4Code() == null || !path.isic4Code().matches("[0-9]{4}") || "0000".equals(path.isic4Code())
                    || path.isic5Code() == null || !path.isic5Code().matches("[0-9]{4}") || "0000".equals(path.isic5Code())
                    || path.sourceRow() < 2) {
                problems.add(problem("INVALID_PATH", "원본 연계 경로와 행 위치를 확인하세요"));
                continue;
            }
            if (!seen.add(List.of(path.ksicCode(), path.isic4Code(), path.isic5Code()))) {
                problems.add(problem("DUPLICATE_PATH", "같은 3단계 연계 경로가 두 번 나옵니다"));
            }
            pathPairs.add(List.of(path.ksicCode(), path.isic5Code()));
        }
        if (!pathPairs.equals(pairs)) problems.add(problem("INVALID_PATH", "후보와 원본 연계 경로가 일치하지 않습니다"));
        return new IndustryMappingWorkbook(normalized, links, industries, paths, rowCounts,
                problems.stream().distinct().toList());
    }

    private static WorkbookValidationError problem(String code, String message) {
        return new WorkbookValidationError("KSIC11_ISIC5_MASTER", 0, 0, "", code, message);
    }

    /** 같은 후보에 도달하는 경로를 합쳐 버리지 않도록 원본 행과 중간 차수를 보존한다. */
    public record MappingPath(String ksicCode, String isic4Code, String isic5Code, int sourceRow) {}
}
