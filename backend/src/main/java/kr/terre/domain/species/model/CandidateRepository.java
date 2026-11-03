package kr.terre.domain.species.model;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 기존 후보·검토 이력 표의 조회와 변경 포트. */
public interface CandidateRepository {
    List<Candidate> list(CandidateStatus status, Long projectId, CandidateSourceKind sourceKind, int limit);
    Map<CandidateStatus, Long> counts();
    List<Candidate> findAll(List<Long> ids);
    /** 같은 트랜잭션에서 번호 오름차순으로 잠가 직전 상태를 읽는다. */
    List<Candidate> lock(List<Long> ids);
    void review(List<Candidate> changed, CandidateReview review, long reviewerId);
    List<CandidateHistory> history(long id);
    Optional<String> filePath(long id);
    List<DocumentSpeciesScreener.Name> endangeredNames();
    int insertDocument(DocumentUpload upload, String extractor, List<DocumentSpeciesScreener.Mention> mentions);
    void logDocumentFailure(DocumentUpload upload);
    /** 해당 읍면동에 후보유지된 종. 관측 자료나 진단 수치를 만들지는 않는다. */
    Set<String> approvedSpecies(String regionCode);

    record DocumentUpload(long projectId, String regionCode, long memberId, String displayName,
                          long sizeBytes, String sha256, String filePath) {}
}
