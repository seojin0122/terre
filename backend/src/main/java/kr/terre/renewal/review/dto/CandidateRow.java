package kr.terre.renewal.review.dto;

/**
 * 종 · 지역 후보 하나(기능명세 31행).
 *
 * @param sourceKind DOCUMENT(문서에서 종명을 찾음) · PUBLIC_RECORD(공개 관측 자료) · MANUAL(직접 적음)
 * @param sourceRef  출처 안 위치(문서 쪽 "p.3" 등)
 * @param quote      출처에서 종명이 나온 부분(짧게)
 * @param extractor  후보를 찾은 방법(예: rules:species-name-match/1). AI 로 찾았으면 그 모델 이름
 * @param status     UNREVIEWED(미검토) · KEEP(후보유지 = 승인) · NEED_MORE(추가근거필요) · EXCLUDED(제외)
 */
public record CandidateRow(long id, String regionCode, String regionName, Long projectId, String project, String ktsn, String speciesName,
                           String grade, String sourceKind, String sourceLabel, String sourceRef, String quote, Integer mentionCount,
                           Integer observedYear, String license, String extractor, boolean hasFile, String status, String statusComment,
                           String reviewedBy, String reviewedAt, String createdAt) {
}
