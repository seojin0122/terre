package kr.terre.domain.evidence.model;

/** 범위·불검출·미측정과 실제 0을 원문 표현 그대로 구분한다. */
public record SurveySummary(String item, String period, Integer baselineYear, String baselineValue,
        String currentValue, String unit, String compliance, String measures, String method, int sourcePage) {
    public SurveySummary {
        if (item == null || item.isBlank() || item.length() > 300
                || period == null || period.isBlank() || period.length() > 300 || sourcePage < 1
                || baselineYear != null && (baselineYear < 1 || baselineYear > 9999)
                || tooLong(baselineValue, 2000) || tooLong(currentValue, 2000) || tooLong(unit, 100)
                || tooLong(compliance, 2000) || tooLong(measures, 10000) || tooLong(method, 3000))
            throw new IllegalArgumentException("요약표 항목·시기·원문 쪽과 입력 길이를 확인해 주세요.");
    }
    private static boolean tooLong(String value, int max) { return value != null && value.length() > max; }
}
