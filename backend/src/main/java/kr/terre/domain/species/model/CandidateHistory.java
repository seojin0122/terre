package kr.terre.domain.species.model;

import java.time.OffsetDateTime;

/** 후보 상태와 메모를 바꾼 이력 한 건. */
public record CandidateHistory(CandidateStatus fromStatus, CandidateStatus toStatus, String comment,
        String reviewedBy, OffsetDateTime reviewedAt) {
}
