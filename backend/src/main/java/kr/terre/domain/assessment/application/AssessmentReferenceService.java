package kr.terre.domain.assessment.application;

import java.util.Map;
import kr.terre.domain.assessment.model.AssessmentVersionRepository;
import kr.terre.domain.reference.application.CurrentReferenceVersions;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 계산에 사용한 읽기 시점과 새 진단의 버전 기록을 같은 트랜잭션으로 묶는다. */
@Service
@RequiredArgsConstructor
public class AssessmentReferenceService {
    private final CurrentReferenceVersions references;
    private final AssessmentVersionRepository repository;
    public record Prepared(Map<String, Long> versions, long transactionId) {
        public Prepared { versions = Map.copyOf(versions); }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Prepared prepare() {
        requireConsistentWrite();
        try {
            var versions = references.active();
            if (!versions.containsKey("INDUSTRY_PRESSURE") || !versions.containsKey("ISSUE_ACTIVITY"))
                throw new CustomException(ErrorCode.REFERENCE_VERSION_CONFLICT);
            return new Prepared(versions, repository.transactionId());
        } catch (CustomException e) { throw e; }
        catch (RuntimeException e) { throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(long assessmentId, Prepared prepared) {
        requireConsistentWrite();
        try {
            if (prepared == null || prepared.transactionId() != repository.transactionId()
                    || !repository.recordFresh(assessmentId, prepared.versions()))
                throw new CustomException(ErrorCode.REFERENCE_VERSION_CONFLICT);
        } catch (CustomException e) { throw e; }
        catch (RuntimeException e) { throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
    }

    private static void requireConsistentWrite() {
        Integer isolation = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly() || isolation == null
                || (isolation != TransactionDefinition.ISOLATION_REPEATABLE_READ
                    && isolation != TransactionDefinition.ISOLATION_SERIALIZABLE))
            throw new CustomException(ErrorCode.REFERENCE_VERSION_CONFLICT);
    }
}
