package kr.terre.renewal.admin.dto;

import java.util.List;

/**
 * 지도에 쓰는 공개 레이어 목록(등록 순서). revision 은 레이어가 바뀔 때마다 달라지는 글자라 타일 주소에 붙여
 * 브라우저가 예전 타일을 다시 쓰지 않게 한다.
 */
public record MapLayers(String revision, List<Layer> layers) {

    /** dashed: 국립공원 주변 3km 처럼 경계선만 점선으로 그리는 레이어 */
    public record Layer(String code, String name, String color, boolean defaultOn, boolean sensitiveArea, String sensitiveType,
                        String source, String refDate, boolean dashed) {
    }
}
