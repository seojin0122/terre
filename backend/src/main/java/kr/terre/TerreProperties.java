package kr.terre;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** application.yml 의 terre.* 설정 */
@ConfigurationProperties(prefix = "terre")
public record TerreProperties(
        String jwtSecret,
        int jwtTtlHours,
        boolean cookieSecure,
        String adminEmail,
        String adminPassword,
        String uploadDir,
        String screeningUrl,
        Duration screeningConnectTimeout,
        Duration screeningReadTimeout) {
}
