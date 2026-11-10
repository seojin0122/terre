package kr.terre.renewal.admin.dto;

/** 레이어 속성 바꾸기. 바꿀 칸만 보낸다(null 은 그대로). refDate 는 yyyy-MM-dd */
public record LayerUpdate(String name, String color, Integer sort, Boolean defaultOn, Boolean isPublic, Boolean sensitiveArea,
                          String sensitiveType, String source, String refDate) {
}
