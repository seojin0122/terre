package kr.terre.domain.map.model;

/** 지도에 표시할 공개 보호지역 레이어. 출처와 기준일은 없으면 null 이다. */
public record MapLayer(String code, String name, String color, boolean defaultOn, boolean sensitiveArea,
        String sensitiveType, String source, String refDate) {

    /** 국립공원 주변 참고 범위는 실제 공원 경계와 구별해 점선으로 표시한다. */
    public boolean dashed() {
        return "NATIONAL_PARK_3KM".equals(code);
    }
}
