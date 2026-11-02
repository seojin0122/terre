package kr.terre.domain.evidence.infrastructure;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.evidence.model.PdfScreener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class HttpPdfScreener implements PdfScreener {
    private final ObjectMapper json;
    private final URI url;
    private final String version;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5)).build();

    public HttpPdfScreener(ObjectMapper json, @Value("${terre.screening-url}") String base,
            @Value("${LLM_MODEL:gpt-6-luna}") String model) {
        this.json = json;
        this.url = URI.create(base.replaceAll("/+$", "") + "/screen");
        this.version = "gms-responses:" + model + ":pdf-evidence-v1";
    }

    @Override public String version() { return version; }

    @Override
    public PdfAnalysis.Result analyze(Path file, String fileName, List<PdfAnalysis.Definition> indicators) {
        try {
            var request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(150))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of(
                            "filePath", file.toAbsolutePath().toString(), "fileName", fileName, "indicators", indicators))))
                    .build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() != 200) {
                    return failure("ANALYZER_UNAVAILABLE");
                }
                byte[] bytes = body.readNBytes(2 * 1024 * 1024 + 1);
                if (bytes.length > 2 * 1024 * 1024) {
                    return failure("INVALID_ANALYZER_OUTPUT");
                }
                PdfAnalysis.Result result = json.readValue(bytes, PdfAnalysis.Result.class);
                if (!version.equals(result.extractor())
                        || result.candidates().stream().anyMatch(c -> indicators.stream().noneMatch(i -> i.id() == c.indicatorId()))) {
                    return failure("INVALID_ANALYZER_OUTPUT");
                }
                return result;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failure("ANALYSIS_INTERRUPTED");
        } catch (tools.jackson.core.JacksonException | IllegalArgumentException e) {
            return failure("INVALID_ANALYZER_OUTPUT");
        } catch (Exception e) {
            // 외부 예외에는 원문·요청 경로가 있을 수 있어 응답·로그에 싣지 않는다.
            return failure("ANALYZER_UNAVAILABLE");
        }
    }

    private PdfAnalysis.Result failure(String code) {
        return new PdfAnalysis.Result(PdfAnalysis.Status.FAILED, version, 0, List.of(), List.of(), code);
    }
}
