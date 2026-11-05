package kr.terre.domain.evidence.infrastructure;

import static org.assertj.core.api.Assertions.*;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.UnexpectedRollbackException;

class JdbcMaterialTransactionFailureTest {
    private final JdbcMaterialTransactionFailure classifier=new JdbcMaterialTransactionFailure();

    @ParameterizedTest @CsvSource({"23505,true","23514,true","23P01,true","40000,true","40001,true",
            "40002,true","40P01,true","P0001,true","08006,false","08007,false","40003,false",
            "57014,false","XX000,false","00000,false"})
    void 확정_롤백만_원본_정리로_분류한다(String state,boolean confirmed) {
        var failure=new TransactionSystemException("synthetic",new IllegalStateException(new SQLException("synthetic",state)));
        assertThat(classifier.rollbackConfirmed(failure)).isEqualTo(confirmed);
    }

    @Test void 명시적_롤백_외의_분류불가_오류는_보존한다() {
        assertThat(classifier.rollbackConfirmed(new UnexpectedRollbackException("synthetic"))).isTrue();
        assertThat(classifier.rollbackConfirmed(new TransactionSystemException("synthetic"))).isFalse();
        assertThat(classifier.rollbackConfirmed(new SQLException("synthetic",(String)null))).isFalse();
        assertThat(classifier.rollbackConfirmed(new AssertionError("synthetic"))).isFalse();
        assertThat(classifier.rollbackConfirmed(new UnexpectedRollbackException("synthetic",new SQLException("synthetic","08007")))).isFalse();
    }
}
