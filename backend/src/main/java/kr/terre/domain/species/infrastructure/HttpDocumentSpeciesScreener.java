package kr.terre.domain.species.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import kr.terre.domain.species.model.DocumentSpeciesScreener;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.http.BoundedHttpExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
class HttpDocumentSpeciesScreener implements DocumentSpeciesScreener {
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final URI url;
    private final ObjectMapper json;

    HttpDocumentSpeciesScreener(ObjectMapper json, @Value("${terre.screening-url}") String base) {
        this.json = json;
        this.url = URI.create(base.replaceAll("/+$", "") + "/species");
    }

    @Override
    public Result extract(Path file, String fileName, List<Name> species) {
        try {
            String body = json.writeValueAsString(Map.of(
                    "filePath", file.toString(), "fileName", fileName, "species", species));
            var request = HttpRequest.newBuilder(url).timeout(TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var response = BoundedHttpExchange.send(http, request, TIMEOUT, 3 * 1024 * 1024, value -> value);
            return switch (response.statusCode()) {
                case 200 -> json.readValue(response.body(), Result.class);
                case 413 -> throw new CustomException(ErrorCode.CANDIDATE_DOCUMENT_LIMIT);
                case 415 -> throw new CustomException(ErrorCode.UPLOAD_TYPE_INVALID, "PDF 또는 DOCX 문서를 올려 주세요.");
                case 422 -> throw new CustomException(ErrorCode.CANDIDATE_DOCUMENT_INVALID);
                default -> throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
            };
        } catch (CustomException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
        } catch (Exception e) {
            // Internal failures can carry a file path or quoted document text.
            throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }
}
