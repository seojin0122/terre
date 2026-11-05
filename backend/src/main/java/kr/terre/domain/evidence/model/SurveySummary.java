package kr.terre.domain.evidence.model;

/** 범위·불검출·미측정과 실제 0을 원문 표현 그대로 구분한다. */
public record SurveySummary(String item, String period, Integer baselineYear, String baselineValue,
        String currentValue, String unit, String compliance, String measures, String method, int sourcePage) {
    public SurveySummary {
        if (item == null || item.isBlank() || invalidText(item, 300)
                || period == null || period.isBlank() || invalidText(period, 300) || sourcePage < 1
                || baselineYear != null && (baselineYear < 1 || baselineYear > 9999)
                || invalidText(baselineValue, 2000) || invalidText(currentValue, 2000) || invalidText(unit, 100)
                || invalidText(compliance, 2000) || invalidText(measures, 10000) || invalidText(method, 3000))
            throw new IllegalArgumentException("요약표 항목·시기·원문 쪽과 입력 길이를 확인해 주세요.");
    }
    private static boolean invalidText(String value, int max) {
        return value != null && (value.length() > max || value.indexOf('\0') >= 0);
    }
}
