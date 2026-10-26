package kr.terre.domain.region.model;

import java.util.Arrays;
import java.util.List;

/** 한 번의 조회는 중복을 뺀 최대 20개 지역으로 제한한다. */
public record RegionCodes(List<String> values) {
    public RegionCodes {
        if (values == null || values.isEmpty() || values.size() > 20
                || values.stream().anyMatch(code -> code == null || !code.matches("[0-9]{2,20}"))) {
            throw new IllegalArgumentException("지역 코드를 1~20개 지정해 주세요.");
        }
        values = values.stream().distinct().sorted().toList();
    }

    public static RegionCodes parse(String text) {
        if (text == null || text.length() > 500) throw new IllegalArgumentException("지역 코드가 필요합니다.");
        return new RegionCodes(Arrays.stream(text.split(",", -1)).map(String::trim).distinct().toList());
    }
}
