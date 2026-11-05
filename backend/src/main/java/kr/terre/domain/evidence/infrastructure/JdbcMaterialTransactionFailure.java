package kr.terre.domain.evidence.infrastructure;

import java.sql.SQLException;
import java.util.Set;
import kr.terre.domain.evidence.model.MaterialTransactionFailure;
import org.springframework.stereotype.Component;
import org.springframework.transaction.UnexpectedRollbackException;

@Component
class JdbcMaterialTransactionFailure implements MaterialTransactionFailure {
    @Override
    public boolean rollbackConfirmed(Throwable failure) {
        for(Throwable cause=failure;cause!=null;cause=cause.getCause()) {
            if(cause instanceof SQLException sql) {
                String state=sql.getSQLState();
                // 40003은 같은 40 계열이어도 완료 여부가 불명확하므로 롤백으로 취급하지 않는다.
                return state!=null && state.length()==5 && (state.startsWith("23")
                        || Set.of("40000","40001","40002","40P01","P0001").contains(state));
            }
        }
        return failure instanceof UnexpectedRollbackException;
    }
}
