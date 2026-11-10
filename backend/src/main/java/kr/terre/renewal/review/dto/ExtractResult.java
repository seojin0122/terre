package kr.terre.renewal.review.dto;

import java.util.List;

/**
 * 문서에서 종 후보 찾기 결과.
 *
 * @param mentions   종명이 나온 (종, 쪽) 수
 * @param created    새로 만든 후보 수
 * @param duplicates 이미 있던 후보라 건너뛴 수(같은 프로젝트 · 문서 내용 · 지역 · 종 · 쪽)
 */
public record ExtractResult(String fileName, String fileKind, int units, String extractor, int mentions, int created, int duplicates,
                            List<String> warnings) {
}
