package kr.terre.domain.species.presentation;

import java.time.OffsetDateTime;
import kr.terre.domain.species.model.Candidate;

public record CandidateResponse(long id, String regionCode, String regionName, Long projectId, String project,
        String ktsn, String speciesName, String grade, String sourceKind, String sourceLabel, String sourceRef,
        String quote, Integer mentionCount, Integer observedYear, String license, String extractor, boolean hasFile,
        String status, String statusComment, String reviewedBy, OffsetDateTime reviewedAt, OffsetDateTime createdAt) {
    static CandidateResponse from(Candidate c) {
        return new CandidateResponse(c.id(), c.regionCode(), c.regionName(), c.projectId(), c.project(), c.ktsn(),
                c.speciesName(), c.grade(), c.sourceKind().name(), c.sourceLabel(), c.sourceRef(), c.quote(),
                c.mentionCount(), c.observedYear(), c.license(), c.extractor(), c.hasFile(), c.status().name(),
                c.statusComment(), c.reviewedBy(), c.reviewedAt(), c.createdAt());
    }
}
