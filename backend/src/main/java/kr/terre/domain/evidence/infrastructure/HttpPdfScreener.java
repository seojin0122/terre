package kr.terre.domain.evidence.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.evidence.model.PdfScreener;
import kr.terre.global.http.BoundedHttpExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Component
public class HttpPdfScreener implements PdfScreener {
    private final ObjectMapper json;
    private final URI url;
    private final String version;
    private final Duration timeout;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5)).build();

    @Autowired
    public HttpPdfScreener(ObjectMapper json, @Value("${terre.screening-url}") String base,
            @Value("${LLM_MODEL:gpt-6-luna}") String model) {
        this(json,base,model,Duration.ofSeconds(900));
    }
    HttpPdfScreener(ObjectMapper json,String base,String model,Duration timeout) {
        this.json = json;
        this.url = URI.create(base.replaceAll("/+$", "") + "/screen");
        this.version = "gms-responses:" + model + ":pdf-evidence-v10";
        this.timeout=timeout;
    }

    @Override public String version() { return version; }

    @Override
    public PdfAnalysis.Result analyze(Path file, String fileName, List<PdfAnalysis.Definition> indicators) {
        return analyze(file, fileName, indicators, null);
    }

    @Override
    public PdfAnalysis.Result analyze(Path file, String fileName, List<PdfAnalysis.Definition> indicators, PdfAnalysis.Resume resume) {
        try {
            Map<String,Object> payload = new HashMap<>(Map.of("filePath", file.toAbsolutePath().toString(),
                    "fileName", fileName, "indicators", indicators));
            if (resume != null) {
                var resumed = json.valueToTree(Map.of("candidates", resume.candidates(),
                        "units", resume.units().stream().map(PdfAnalysisUnitJson::from).toList()));
                for (int c = 0; c < resume.candidates().size(); c++) {
                    var ranges = resume.candidates().get(c).visualRanges();
                    for (int r = 0; r < ranges.size(); r++) {
                        var range = (ObjectNode) resumed.get("candidates").get(c).get("visualRanges").get(r);
                        // Python JSON의 float 변환을 거치지 않고 Decimal로 읽게 한다.
                        range.put("lowerBound", ranges.get(r).lowerBound().toPlainString());
                        range.put("upperBound", ranges.get(r).upperBound().toPlainString());
                    }
                }
                payload.put("resume", resumed);
            }
            var request = HttpRequest.newBuilder(url).timeout(timeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)))
                    .build();
            return BoundedHttpExchange.send(http,request,timeout,2*1024*1024,response -> {
                if (response.statusCode() != 200) {
                    return failure("ANALYZER_UNAVAILABLE");
                }
                PdfAnalysis.Result result;
                try {
                    result = json.readValue(response.body(), AnalysisResponseJson.class).toModel();
                } catch (RuntimeException error) {
                    return failure("INVALID_ANALYZER_OUTPUT");
                }
                if (!version.equals(result.extractor())
                        || result.candidates().stream().anyMatch(c -> indicators.stream().noneMatch(i -> i.id() == c.indicatorId()))
                        || result.units().stream().flatMap(u -> u.indicatorIds().stream())
                            .anyMatch(id -> indicators.stream().noneMatch(i -> i.id() == id))) {
                    return failure("INVALID_ANALYZER_OUTPUT");
                }
                return result;
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failure("ANALYSIS_INTERRUPTED");
        } catch (Exception e) {
            Throwable cause=e;
            while(cause.getCause()!=null) cause=cause.getCause();
            if(cause instanceof java.util.concurrent.TimeoutException || cause instanceof java.net.http.HttpTimeoutException)
                return failure("ANALYSIS_TIMEOUT");
            if(cause instanceof tools.jackson.core.JacksonException || cause instanceof IllegalArgumentException || cause instanceof BoundedHttpExchange.TooLarge)
                return failure("INVALID_ANALYZER_OUTPUT");
            // 외부 예외에는 원문·요청 경로가 있을 수 있어 응답·로그에 싣지 않는다.
            return failure("ANALYZER_UNAVAILABLE");
        }
    }

    private record AnalysisResponseJson(PdfAnalysis.Status status, String extractor, int pageCount,
            List<PdfAnalysis.Candidate> candidates, List<String> warnings, String errorCode,
            List<PdfAnalysisUnitJson> units) {
        PdfAnalysis.Result toModel() {
            return new PdfAnalysis.Result(status, extractor, pageCount, candidates, warnings, errorCode,
                    units == null ? List.of() : units.stream().map(PdfAnalysisUnitJson::toModel).toList());
        }
    }

    private PdfAnalysis.Result failure(String code) {
        return new PdfAnalysis.Result(PdfAnalysis.Status.FAILED, version, 0, List.of(), List.of(), code);
    }

    @Override
    public java.util.Optional<byte[]> renderPage(Path file, String fileName, int page, String expectedSha256) {
        try {
            Map<String,Object> payload=new HashMap<>(Map.of("filePath",file.toAbsolutePath().toString(),"fileName",fileName,"page",page));
            if(expectedSha256!=null) payload.put("expectedSha256",expectedSha256);
            var request=HttpRequest.newBuilder(URI.create(url+"/page")).timeout(Duration.ofSeconds(30))
                    .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(
                            json.writeValueAsString(payload))).build();
            return BoundedHttpExchange.send(http,request,Duration.ofSeconds(30),3*1024*1024,response -> {
                if(response.statusCode()==404 || response.statusCode()==422) return java.util.Optional.empty();
                if(response.statusCode()!=200 || !response.headers().firstValue("Content-Type").orElse("").startsWith("image/jpeg"))
                    throw new IllegalStateException("페이지 이미지를 읽지 못했습니다.");
                byte[] image=response.body();
                if(image.length>3*1024*1024 || image.length<3 || image[0]!=(byte)0xff || image[1]!=(byte)0xd8)
                    throw new IllegalStateException("페이지 이미지 형식이 올바르지 않습니다.");
                return java.util.Optional.of(image);
            });
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("페이지 이미지 요청이 중단됐습니다.");
        } catch(Exception e) {
            throw new IllegalStateException("페이지 이미지를 읽지 못했습니다.");
        }
    }
}
