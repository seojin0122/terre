package kr.terre.global.screening;

import java.net.http.HttpClient;
import kr.terre.TerreProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class ScreeningHealthIndicator implements HealthIndicator {

    private final RestClient client;

    @Autowired
    public ScreeningHealthIndicator(TerreProperties properties) {
        if (properties.screeningConnectTimeout().isNegative()
                || properties.screeningConnectTimeout().isZero()
                || properties.screeningReadTimeout().isNegative()
                || properties.screeningReadTimeout().isZero()) {
            throw new IllegalArgumentException("스크리닝 연결·응답 제한 시간은 0보다 커야 해요");
        }
        var httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.screeningConnectTimeout())
                .build();
        var requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.screeningReadTimeout());
        this.client = RestClient.builder()
                .baseUrl(properties.screeningUrl())
                .requestFactory(requestFactory)
                .build();
    }

    ScreeningHealthIndicator(RestClient client) {
        this.client = client;
    }

    @Override
    public Health health() {
        try {
            var response = client.get().uri("/health").retrieve().toEntity(ScreeningStatus.class);
            var body = response.getBody();
            if (response.getStatusCode() == HttpStatus.OK && body != null && "ok".equals(body.status())) {
                return Health.up().build();
            }
        } catch (RestClientException exception) {
            // 내부 주소·응답 원문이 상태 조회나 로그에 드러나지 않도록 예외를 전달하지 않아요.
        }
        return Health.down().build();
    }

    private record ScreeningStatus(String status) {
    }
}
