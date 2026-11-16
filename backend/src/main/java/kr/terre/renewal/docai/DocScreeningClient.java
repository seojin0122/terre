package kr.terre.renewal.docai;

import kr.terre.renewal.RenewalProperties;
import org.springframework.stereotype.Component;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Map;

/**
 * 분석 서비스(screening)의 AI 문서 분석 경로 부르기. 서버끼리만 쓴다.
 * 파일은 두 서비스가 같이 보는 업로드 폴더 안의 상대 경로로 넘긴다. 실패는 코드로 돌려주고, 후보 없음으로 바꾸지 않는다.
 */
@Component("renewalDocScreeningClient")
public class DocScreeningClient {

    /** 단위 하나(사실 추출 + 항목 연결)의 최대 대기. 분석 서비스 안의 GMS 호출마다 시간 제한이 따로 있다 */
    static final Duration UNIT_TIMEOUT = Duration.ofMinutes(12);
    static final Duration SHORT_TIMEOUT = Duration.ofMinutes(2);

    private final RenewalProperties props;
    private final kr.terre.global.storage.AttachmentStore files;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public DocScreeningClient(RenewalProperties props, ObjectMapper json, kr.terre.global.storage.AttachmentStore files) {
        this.files = files;
        this.props = props;
        this.json = json;
    }

    /** 분석 서비스가 돌려준 실패. code 는 화면이 쉬운 말로 바꾼다 */
    public static class ScreeningFailure extends RuntimeException {
        public final String code;
        public final int status;

        public ScreeningFailure(int status, String code) {
            super(code);
            this.status = status;
            this.code = code;
        }
    }

    /** 업로드 폴더 기준 상대 경로 */
    public String relative(String storagePath) {
        return storagePath; // opaque AttachmentStore key; materialize only for the duration of an HTTP call
    }

    public JsonNode inspect(String rel, String sha) {
        return post("/renewal-doc/inspect", Map.of("filePath", rel, "expectedSha256", sha), SHORT_TIMEOUT);
    }

    public JsonNode inspect(String rel, String sha, String mime) {
        return post("/renewal-doc/inspect", Map.of("filePath", rel, "expectedSha256", sha, "mime", mime), SHORT_TIMEOUT);
    }

    public JsonNode unit(Map<String, Object> body) {
        return post("/renewal-doc/unit", body, UNIT_TIMEOUT);
    }

    public JsonNode ocrCheck(Map<String, Object> body) {
        return post("/renewal-doc/ocr-check", body, SHORT_TIMEOUT);
    }

    /** 과거 결과의 표시용 위치만 계산한다. 장애가 상세 화면을 오래 붙잡지 않도록 짧게 기다린다. */
    public JsonNode ocrDisplayRegions(Map<String, Object> body) {
        return post("/renewal-doc/ocr-check", body, Duration.ofSeconds(3));
    }

    public JsonNode ocr(String key, String sha, int page) {
        return ocr(key, sha, page, MediaType.APPLICATION_PDF_VALUE);
    }

    public JsonNode ocr(String key, String sha, int page, String mime) {
        return post("/renewal-doc/ocr", Map.of("filePath", key, "expectedSha256", sha, "page", page, "mime", mime), UNIT_TIMEOUT);
    }

    public byte[] render(String rel, String sha, int page, int px) {
        return render(rel, sha, page, px, MediaType.APPLICATION_PDF_VALUE);
    }

    public byte[] render(String rel, String sha, int page, int px, String mime) {
        try (var copy = files.open(rel).orElseThrow(() -> new ScreeningFailure(404, "FILE_UNAVAILABLE"))) {
        HttpRequest req = request("/renewal-doc/render", Map.of("filePath", copy.path().toAbsolutePath().toString(), "expectedSha256", sha, "page", page, "maxPx", px, "mime", mime), SHORT_TIMEOUT);
        try {
            HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() != 200) throw failure(res.statusCode(), new String(res.body(), java.nio.charset.StandardCharsets.UTF_8));
            return res.body();
        } catch (IOException e) {
            throw new ScreeningFailure(503, "SCREENING_UNAVAILABLE");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ScreeningFailure(503, "SCREENING_UNAVAILABLE");
        }
        }
    }

    private HttpRequest request(String path, Map<String, Object> body, Duration timeout) {
        return HttpRequest.newBuilder(URI.create(props.screeningUrl() + path)).timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
    }

    private JsonNode post(String path, Map<String, Object> body, Duration timeout) {
        if (body.get("filePath") instanceof String key) {
            try (var copy = files.open(key).orElseThrow(() -> new ScreeningFailure(404, "FILE_UNAVAILABLE"))) {
                var local = new java.util.LinkedHashMap<String,Object>(body);
                local.put("filePath", copy.path().toAbsolutePath().toString());
                return sendPost(path, local, timeout);
            }
        }
        return sendPost(path, body, timeout);
    }

    private JsonNode sendPost(String path, Map<String, Object> body, Duration timeout) {
        try {
            HttpResponse<String> res = http.send(request(path, body, timeout), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) throw failure(res.statusCode(), res.body());
            return json.readTree(res.body());
        } catch (java.net.http.HttpTimeoutException e) {
            throw new ScreeningFailure(504, "ANALYSIS_TIMEOUT");
        } catch (IOException e) {
            throw new ScreeningFailure(503, "SCREENING_UNAVAILABLE");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ScreeningFailure(503, "SCREENING_UNAVAILABLE");
        }
    }

    private ScreeningFailure failure(int status, String body) {
        String code = "SCREENING_ERROR";
        try {
            JsonNode n = json.readTree(body);
            JsonNode reason = n.hasNonNull("code") ? n.path("code") : n.path("detail");
            if (reason.isString()) code = errorCode(reason.asString(), code);
        } catch (RuntimeException ignored) {
            // 본문이 JSON 이 아니면 기본 코드
        }
        return new ScreeningFailure(status, code);
    }

    static String errorCode(String value, String fallback) {
        return value != null && value.matches("[A-Z][A-Z0-9_]{0,59}") ? value : fallback;
    }
}
