package kr.terre.domain.reference.infrastructure.workbook.parser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.terre.domain.reference.infrastructure.workbook.WorkbookTable;
import kr.terre.domain.reference.model.CompanyWorkbookData.Indicator;

public final class IndicatorSheetParser {
    // "framework" 칸에서 낱말(공백으로 나뉜 조각)을 찾는 정규식.
    private static final Pattern WORD = Pattern.compile("\\S+");
    // 코드 뒤에 "(설명)" 형태로 붙은 꼬리를 찾는 정규식.
    private static final Pattern TRAILING_PAREN = Pattern.compile("\\s*\\([^()]+\\)");
    // 코드 뒤에 괄호 없이 "공백+설명" 형태로 붙은 꼬리를 찾는 정규식.
    private static final Pattern TRAILING_TEXT = Pattern.compile("\\s+[^()]+");
    // normalize() 에서 지울 구분자(공백·밑줄·가운뎃점). 호출마다 새로 컴파일하지 않도록 미리 만들어 둔다.
    private static final Pattern SEPARATORS = Pattern.compile("[\\s_·]");
    // 근거 확보 상태 한글 표기를 코드 값으로 바꾸는 표.
    private static final Map<String, String> CLASSES = Map.of("확보완료", "SECURED", "확보가능", "OBTAINABLE", "기업입력", "CORP_INPUT");

    // 등록된 기준코드를 "구분자 없이·대문자"로 바꾼 꼴 → 원래 코드 로 찾을 수 있게 미리 모아 둔다.
    private final Map<String, String> byNormalizedCode;
    // 정규화하면 같아지는 코드가 둘 이상 등록된 키. resolveFramework 가 이 키를 만나면 더 짧은
    // 자를 위치로 넘어가지 않고 바로 거절해야, 모호한 코드가 조용히 다른(더 짧은) 코드로 둔갑하지 않는다.
    private final Set<String> ambiguousNormalizedCodes;

    public IndicatorSheetParser(Set<String> knownFrameworkCodes) {
        // 생성자에서 받은 기준코드 목록을 정규화한 키로 다시 모은다.
        Map<String, String> byNormalized = new HashMap<>();
        Set<String> ambiguous = new HashSet<>();
        // knownFrameworkCodes 에 들어 있는 코드마다 정규화한 키를 만들어 원래 코드와 짝지어 담는다.
        for (String code : knownFrameworkCodes) {
            // 예: code = "ESRS_E4" 이면 normalize(code) = "ESRSE4" 가 키가 되고 값은 "ESRS_E4" 그대로 저장된다.
            String key = normalize(code);
            // 정규화하면 빈 문자열이 되는 코드(구분자로만 이뤄진 코드)는 아무 칸이나 걸릴 수 있으니 등록하지 않는다.
            if (key.isEmpty() || ambiguous.contains(key)) {
                continue;
            }
            String existing = byNormalized.put(key, code);
            if (existing != null) {
                // 이미 이 키로 다른 코드(existing)가 들어 있었다(Set 이라 code 와 같을 수는 없다).
                // 둘 중 하나를 조용히 고르지 않고, 이 키는 모호하다고 표시해 매칭에서 뺀다.
                byNormalized.remove(key);
                ambiguous.add(key);
            }
        }
        // 필드에 완성된 표를 담아 parse() 에서 계속 쓸 수 있게 한다.
        this.byNormalizedCode = byNormalized;
        this.ambiguousNormalizedCodes = ambiguous;
    }

    public List<Indicator> parse(WorkbookTable table) {
        if (table == null || !table.require("framework", "indicator_id", "evidence_id", "evidence_name_ko", "evidence_class")) {
            return List.of();
        }
        List<Indicator> result = new ArrayList<>();
        Map<String, Integer> sorts = new LinkedHashMap<>();
        for (var row : table.rows()) {
            String raw = table.get(row, "framework");
            if (raw.isEmpty()) {
                table.problem(row, "framework", "REQUIRED_VALUE", "공시 기준이 비어 있습니다");
                continue;
            }
            // raw 칸에서 등록된 기준코드를 찾아낸다. 못 찾으면 null.
            String framework = resolveFramework(raw);
            if (framework == null) {
                table.warning(row, "framework", "UNKNOWN_FRAMEWORK", "지원하지 않는 공시 기준의 행을 건너뛰었습니다");
                continue;
            }
            String input = table.get(row, "input_type").toLowerCase(Locale.ROOT);
            if (!Set.of("auto", "map", "text", "number", "file", "csv").contains(input)) {
                table.warning(row, "input_type", "UNKNOWN_INPUT_TYPE", "입력 방식을 text로 읽었습니다");
                input = "text";
            }
            String classification = CLASSES.getOrDefault(WorkbookTable.compact(table.get(row, "evidence_class")), "");
            result.add(new Indicator(framework, table.get(row, "evidence_id"), table.get(row, "evidence_name_ko"),
                    table.get(row, "indicator_id"), table.optional(row, "indicator_name_ko"),
                    table.optional(row, "indicator_name_orig"), table.optional(row, "summary_ko"),
                    table.optional(row, "leap_stage"), classification, table.optional(row, "supply_channel"), input,
                    table.optional(row, "mvp_scope"), table.optional(row, "gri_tnfd_crosswalk"),
                    table.optional(row, "esrs_set1_crosswalk"), sorts.merge(framework, 1, Integer::sum), table.source(row)));
        }
        return result;
    }

    /**
     * raw 칸에서 등록된 공시 기준 코드를 찾는다. 코드 뒤에 괄호 설명이나 공백+설명이 더 있어도 코드만 뽑는다.
     * 못 찾으면(등록 안 된 코드거나 설명이 잘못 붙었으면) null.
     */
    private String resolveFramework(String raw) {
        // 앞뒤 공백을 지운 원문.
        String trimmed = raw.trim();
        // 1) 코드일 수 있는 "자를 위치" 후보를 모은다: 공백으로 나뉘는 낱말 끝, 그리고 '(' 바로 앞.
        //    긴 후보부터 보려고 내림차순으로 정렬한다.
        TreeSet<Integer> cuts = new TreeSet<>(Comparator.reverseOrder());
        // 낱말 경계를 찾는 매처.
        Matcher words = WORD.matcher(trimmed);
        // 공백으로 나뉜 낱말이 끝나는 위치를 모두 자를 위치 후보로 담는다.
        while (words.find()) {
            cuts.add(words.end());
        }
        // 문자열을 한 글자씩 보며 '(' 바로 앞 위치도 자를 위치 후보로 담는다.
        for (int i = 0; i < trimmed.length(); i++) {
            if (trimmed.charAt(i) == '(') {
                cuts.add(i);
            }
        }
        // 2) 각 자를 위치에서 앞부분(후보 코드)이 등록된 코드와 같은지 보고, 뒤에 남는 부분(remainder)이
        //    비어 있거나 "(설명)" 하나이거나 "공백+설명(괄호 없이)"일 때만 그 코드로 인정한다.
        for (int cut : cuts) {
            // 앞부분을 코드 후보로 잘라낸다.
            String candidate = trimmed.substring(0, cut);
            String key = normalize(candidate);
            // 이 자를 위치가 모호한 코드(둘 이상의 등록 코드가 겹치는 키)와 같으면, 더 짧은 자를 위치로
            // 넘어가 엉뚱한 코드로 둔갑하지 않도록 바로 거절한다.
            if (ambiguousNormalizedCodes.contains(key)) {
                return null;
            }
            // 정규화한 후보가 등록된 코드 표에 있는지 찾는다. 없으면 null.
            String code = byNormalizedCode.get(key);
            if (code == null) {
                continue;
            }
            // 코드 뒤에 남은 나머지 부분(설명이 더 붙어 있는지).
            String remainder = trimmed.substring(cut);
            // 나머지가 비어 있거나, "(설명)" 형태거나, "공백+설명" 형태면 이 코드를 그대로 쓴다.
            if (remainder.isEmpty() || TRAILING_PAREN.matcher(remainder).matches()
                    || TRAILING_TEXT.matcher(remainder).matches()) {
                return code;
            }
        }
        // 어떤 자를 위치도 등록된 코드와 맞지 않으면 알 수 없는 기준으로 처리한다.
        return null;
    }

    /** 공백 · 밑줄(_) · 가운뎃점(·) 을 지우고 대문자로 바꾼다. "GRI 101" 과 "GRI101", "ESRS_E4" 와 "ESRS·E4" 를 같게 본다. */
    private static String normalize(String value) {
        return SEPARATORS.matcher(value).replaceAll("").toUpperCase(Locale.ROOT);
    }
}
