package kr.terre.domain.evidence.model;

/** 원본을 지워도 되는 확정 롤백과, 결과를 알 수 없는 커밋 실패를 구분한다. */
public interface MaterialTransactionFailure {
    boolean rollbackConfirmed(Throwable failure);
}
