package kr.terre.domain.evidence.infrastructure;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class CompanyReviewExecution {
    /** 대기 중 임대가 만료되지 않게 즉시 실행할 수 있는 작업만 받는다. 진행은 DB에 남긴다. */
    @Bean("companyReviewExecutor")
    public ThreadPoolTaskExecutor executor() {
        var executor=new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);executor.setMaxPoolSize(2);executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("company-evidence-review-");
        return executor;
    }
}
