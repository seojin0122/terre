package kr.terre.domain.report.infrastructure;

import java.util.concurrent.Executor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 보고서 파일 생성은 HTTP 요청과 분리하며 대기열이 넘치면 실패 상태로 돌려준다. */
@Configuration
public class ReportExportConfiguration {
    @Bean("reportExportTransactions")
    public TransactionTemplate reportExportTransactions(PlatformTransactionManager manager) {
        var template = new TransactionTemplate(manager);
        // afterCommit 호출에서도 이미 끝난 요청 트랜잭션에 다시 참여하지 않는다.
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    @Bean("reportExportExecutor")
    public Executor reportExportExecutor(@Value("${terre.report-export-queue-capacity:16}") int capacity) {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(capacity);
        executor.setThreadNamePrefix("report-export-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }
}
