package kr.terre.domain.species.model;

import java.util.LinkedHashSet;
import java.util.List;

/** 후보유지가 승인이다. 추가근거필요·제외에는 이유를 남긴다. */
public record CandidateReview(List<Long> ids, CandidateStatus status, String comment) {
    public static final int MAX_CANDIDATES = 1000;

    public CandidateReview {
        if (ids == null || ids.isEmpty() || ids.size() > MAX_CANDIDATES
                || ids.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("검토할 후보를 1~1000건 골라 주세요.");
        }
        if (status == null) throw new IllegalArgumentException("검토 상태를 골라 주세요.");
        ids = List.copyOf(new LinkedHashSet<>(ids));
        comment = comment == null || comment.isBlank() ? null : comment.strip();
        if (comment != null && (comment.length() > 500 || comment.indexOf('\0') >= 0)) {
            throw new IllegalArgumentException("메모는 NUL 문자 없이 500자까지 적어 주세요.");
        }
        if ((status == CandidateStatus.NEED_MORE || status == CandidateStatus.EXCLUDED) && comment == null) {
            throw new IllegalArgumentException("추가근거필요·제외는 이유를 적어 주세요.");
        }
    }

    public boolean changes(Candidate candidate) {
        return status != candidate.status() || !java.util.Objects.equals(comment, candidate.statusComment());
    }
}
