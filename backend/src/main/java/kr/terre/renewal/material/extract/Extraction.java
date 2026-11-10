package kr.terre.renewal.material.extract;

import java.util.List;

/**
 * Excel 을 읽은 결과.
 *
 * @param mappingVersion 어떤 추출 기준으로 읽었는지. 상세 정의서 전에는 잠정 기준이다
 * @param notes          읽지 않고 남긴 부분이나 정의서로 정해야 할 부분
 */
public record Extraction(String mappingVersion, List<ExtractedValue> values, List<String> notes) {
}
