package kr.terre;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** application.yml 의 terre.* 설정 */
@ConfigurationProperties(prefix = "terre")
public record TerreProperties(
        String jwtSecret,
        // 액세스 토큰 유효 시간(분)
        int accessTtlMinutes,
        // 리프레시 토큰 유효 기간(일)
        int refreshTtlDays,
        boolean cookieSecure,
        String adminEmail,
        String adminPassword,
        String uploadDir,
        String screeningUrl,
        Duration screeningConnectTimeout,
        Duration screeningReadTimeout) {
}
