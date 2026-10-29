package kr.terre.domain.site.model;

import java.util.List;

/** 사업장 조회에 함께 표시하는 기존 압력 근거와 현재 국제 분류 연결. */
public record IndustryClassification(List<IndustryIsic> pressureIsics, IndustryMapping industryMapping) {
    public IndustryClassification {
        pressureIsics = List.copyOf(pressureIsics);
    }

    public static IndustryClassification empty() {
        return new IndustryClassification(List.of(), null);
    }
}
