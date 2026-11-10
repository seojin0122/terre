package kr.terre.renewal;

import kr.terre.TerreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RenewalConfiguration {
    @Bean
    RenewalProperties renewalProperties(TerreProperties existing,
            @Value("${LLM_MODEL:}") String model,
            @Value("${DOC_ANALYSIS_ENABLED:}") String explicitEnabled,
            @Value("${LLM_PROVIDER:rules}") String provider,
            @Value("${OCR_WORKER_TOKEN:}") String workerToken) {
        boolean enabled = explicitEnabled.isBlank() ? "api".equalsIgnoreCase(provider) : Boolean.parseBoolean(explicitEnabled);
        return new RenewalProperties(existing.uploadDir(), existing.screeningUrl(), model, enabled, workerToken);
    }
}
