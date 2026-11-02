package kr.terre.domain.species.model;

import java.time.OffsetDateTime;

/** 검토 화면에 필요한 후보와 출처. 저장 파일의 실제 경로는 포함하지 않는다. */
public record Candidate(long id, String regionCode, String regionName, Long projectId, String project,
        String ktsn, String speciesName, String grade, CandidateSourceKind sourceKind, String sourceLabel,
        String sourceRef, String quote, Integer mentionCount, Integer observedYear, String license,
        String extractor, boolean hasFile, CandidateStatus status, String statusComment, String reviewedBy,
        OffsetDateTime reviewedAt, OffsetDateTime createdAt) {
}
