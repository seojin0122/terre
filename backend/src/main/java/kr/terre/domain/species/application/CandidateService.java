package kr.terre.domain.species.application;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.species.model.Candidate;
import kr.terre.domain.species.model.CandidateDocumentStore;
import kr.terre.domain.species.model.CandidateHistory;
import kr.terre.domain.species.model.CandidateRepository;
import kr.terre.domain.species.model.CandidateReview;
import kr.terre.domain.species.model.CandidateSourceKind;
import kr.terre.domain.species.model.CandidateStatus;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CandidateService {
    public static final int LIST_LIMIT = 1000;
    private final CandidateRepository candidates;
    private final CandidateDocumentStore documents;

    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    public List<Candidate> list(Actor actor, String status, Long projectId, String sourceKind) {
        if (projectId != null && projectId <= 0) throw invalid("프로젝트 번호를 확인해 주세요.");
        return candidates.list(value(CandidateStatus.class, status), projectId,
                value(CandidateSourceKind.class, sourceKind), LIST_LIMIT);
    }

    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    public Map<CandidateStatus, Long> counts(Actor actor) {
        return candidates.counts();
    }

    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<CandidateHistory> history(Actor actor, long id) {
        requireCandidate(id);
        return candidates.history(id);
    }

    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<Candidate> review(Actor actor, List<Long> ids, String status, String comment) {
        CandidateReview review;
        try { review = new CandidateReview(ids, value(CandidateStatus.class, status), comment); }
        catch (IllegalArgumentException e) { throw invalid(e.getMessage()); }
        List<Candidate> locked = candidates.lock(review.ids());
        if (locked.size() != review.ids().size()) throw new CustomException(ErrorCode.CANDIDATE_NOT_FOUND);
        candidates.review(locked.stream().filter(review::changes).toList(), review, actor.memberId());
        Map<Long, Candidate> saved = candidates.findAll(review.ids()).stream()
                .collect(Collectors.toMap(Candidate::id, Function.identity()));
        return review.ids().stream().map(saved::get).toList();
    }

    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    public CandidateDocumentStore.Document document(Actor actor, long id) {
        requireCandidate(id);
        return candidates.filePath(id).flatMap(documents::read)
                .orElseThrow(() -> new CustomException(ErrorCode.CANDIDATE_FILE_NOT_FOUND));
    }

    private void requireCandidate(long id) {
        if (id <= 0 || candidates.findAll(List.of(id)).isEmpty())
            throw new CustomException(ErrorCode.CANDIDATE_NOT_FOUND);
    }

    private static <E extends Enum<E>> E value(Class<E> type, String text) {
        if (text == null) return null;
        try { return Enum.valueOf(type, text); }
        catch (IllegalArgumentException e) { throw invalid("상태 또는 출처 종류를 확인해 주세요."); }
    }

    private static CustomException invalid(String message) {
        return new CustomException(ErrorCode.INVALID_REQUEST, message);
    }
}
