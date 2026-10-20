package kr.terre.global.screening;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import kr.terre.TerreProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

@Tag("integration")
class ScreeningHealthIndicatorIntegrationTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "SCREENING_INTEGRATION_URL", matches = ".+")
    void 설정한_실제_FastAPI로_연결한다() {
        new ApplicationContextRunner()
                .withUserConfiguration(ScreeningConfiguration.class)
                .withPropertyValues(
                        "terre.screening-url=" + System.getenv("SCREENING_INTEGRATION_URL"),
                        "terre.screening-connect-timeout=2s",
                        "terre.screening-read-timeout=2s")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var indicator = context.getBean(ScreeningHealthIndicator.class);
                    assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
                });
    }

    @Test
    void 응답_제한시간을_넘기면_DOWN() throws Exception {
        var received = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/health", exchange -> {
            received.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            var properties = new TerreProperties(null, 0, 0, false, null, null, null,
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    Duration.ofSeconds(2), Duration.ofMillis(300));
            var indicator = new ScreeningHealthIndicator(properties);

            var health = assertTimeoutPreemptively(Duration.ofSeconds(3), () -> {
                return indicator.health();
            });
            assertThat(received.await(1, TimeUnit.SECONDS)).isTrue();
            assertThat(health.getStatus()).isEqualTo(Status.DOWN);
            assertThat(health.getDetails()).isEmpty();
        } finally {
            release.countDown();
            server.stop(0);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TerreProperties.class)
    @Import(ScreeningHealthIndicator.class)
    static class ScreeningConfiguration {
    }
}
