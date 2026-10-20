package kr.terre.global.screening;

import java.net.http.HttpTimeoutException;
import java.time.Duration;
import kr.terre.TerreProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.health.contributor.Status;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ScreeningHealthIndicatorTest {

    private MockRestServiceServer server;
    private ScreeningHealthIndicator indicator;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("http://screening.test");
        server = MockRestServiceServer.bindTo(builder).build();
        indicator = new ScreeningHealthIndicator(builder.build());
    }

    @Test
    void 정상_응답이면_UP() {
        server.expect(requestTo("http://screening.test/health"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"status\":\"ok\"}", MediaType.APPLICATION_JSON));

        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"status\":\"down\"}", "{}", "null", "not-json", ""})
    void 응답_형식이나_상태가_다르면_DOWN(String body) {
        server.expect(requestTo("http://screening.test/health"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {201, 302, 404, 503})
    void HTTP_200이_아니면_DOWN(int statusCode) {
        server.expect(requestTo("http://screening.test/health"))
                .andRespond(withStatus(HttpStatus.valueOf(statusCode))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"status\":\"ok\"}"));

        var health = indicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).isEmpty();
        server.verify();
    }

    @Test
    void 시간_초과는_내부_주소를_노출하지_않고_DOWN() {
        server.expect(requestTo("http://screening.test/health"))
                .andRespond(request -> {
                    throw new HttpTimeoutException("http://screening.test/private");
                });

        var health = indicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).isEmpty();
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({"0, 100", "-1, 100", "100, 0", "100, -1"})
    void 무제한이나_음수_제한시간은_허용하지_않는다(long connectMillis, long readMillis) {
        var properties = new TerreProperties(null, 0, 0, false, null, null, null,
                "http://screening.test", Duration.ofMillis(connectMillis), Duration.ofMillis(readMillis));

        assertThatIllegalArgumentException().isThrownBy(() -> new ScreeningHealthIndicator(properties));
    }
}
