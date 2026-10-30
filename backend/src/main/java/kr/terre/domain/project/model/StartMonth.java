package kr.terre.domain.project.model;

/** DB의 일곱 자리 월 형식과 실제 연월 범위를 함께 지킨다. */
public record StartMonth(String value) {
    public StartMonth {
        if (value == null || !value.matches("[0-9]{4}-(0[1-9]|1[0-2])") || value.startsWith("0000-")) {
            throw new IllegalArgumentException("시작월은 2026-10처럼 올바른 연월로 적어 주세요.");
        }
    }
}
