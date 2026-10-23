package kr.terre.domain.disclosure.model;

import java.util.regex.Pattern;

/** 공시 도메인에 넘기는 검증된 대조표의 근거항목 한 줄. */
public record DisclosureIndicator(
        String framework, String code, String name, String disclosureCode, String disclosureName,
        String disclosureNameOrig, String summary, String leapStage, String evidenceClass,
        String supplyChannel, String inputType, String mvpScope, String crosswalkTnfd,
        String crosswalkEsrs, int sort) {

    private static final Pattern GRI_SCREEN_CODE = Pattern.compile("^(101-\\d+)");

    public String evidenceRule() {
        return switch (inputType == null ? "" : inputType) {
            case "auto" -> supplyChannel != null && !supplyChannel.contains("진단")
                    && (supplyChannel.contains("위치") || supplyChannel.contains("레이어")) ? "map" : "diag";
            case "map" -> "site";
            case "csv" -> "monitor";
            default -> "corp";
        };
    }

    public String pillar() {
        String disclosure = disclosureCode == null ? "" : disclosureCode.trim();
        return switch (framework) {
            case "TNFD" -> disclosure.startsWith("Governance") ? "거버넌스" : disclosure.startsWith("Strategy") ? "전략"
                    : disclosure.startsWith("RIM") ? "위험·영향 관리" : disclosure.startsWith("M&T") ? "지표·목표" : "핵심 지표";
            case "GRI101" -> disclosure.matches("101-[123].*") ? "정책·관리" : "영향";
            case "ESRS_E4" -> disclosure.matches("E4-1.*") ? "전략" : disclosure.matches("E4-[23].*") ? "영향·위험 관리" : "지표·목표";
            case "CDSB" -> disclosure.matches("REQ-0[12].*") ? "거버넌스·정책" : "영향·성과";
            default -> null;
        };
    }

    public String screenCode() {
        if (disclosureCode == null) {
            return null;
        }
        String disclosure = disclosureCode.trim();
        if ("TNFD".equals(framework)) {
            String[] parts = disclosure.split("\\s+", 2);
            if (parts.length == 2) {
                String prefix = switch (parts[0]) {
                    case "Governance" -> "GOV";
                    case "Strategy" -> "STR";
                    case "RIM" -> "RIM";
                    case "M&T" -> "MT";
                    default -> null;
                };
                if (prefix != null) {
                    return prefix + "-" + parts[1].replace(" ", "");
                }
            }
        }
        if ("GRI101".equals(framework)) {
            var match = GRI_SCREEN_CODE.matcher(disclosure);
            return match.find() ? match.group(1) : disclosure;
        }
        return disclosure;
    }

    /** 구분 열이 없어 레퍼런스와 같이 '사업장별' 문구가 있는 기업 입력 항목만 따로 받는다. */
    public boolean siteScoped() {
        return "corp".equals(evidenceRule()) && ((name != null && name.contains("사업장별"))
                || (summary != null && summary.contains("사업장별")));
    }
}
