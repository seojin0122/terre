package kr.terre.domain.evidence.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import kr.terre.domain.evidence.model.CompanyEvidenceAnalyzer;
import kr.terre.domain.evidence.model.CompanyEvidenceReview;
import kr.terre.global.http.BoundedHttpExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class HttpCompanyEvidenceAnalyzer implements CompanyEvidenceAnalyzer {
    private static final int MAX_CONTEXT_CHARS=180_000;
    private final ObjectMapper json;
    private final URI url;
    private final HttpClient http=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5)).build();
    public HttpCompanyEvidenceAnalyzer(ObjectMapper json,@Value("${terre.screening-url}")String base) {
        this.json=json;url=URI.create(base.replaceAll("/+$","")+"/review");
    }
    @Override public CompanyEvidenceReview.Result review(CompanyEvidenceReview.Request input) {
        try {
            long sourceChars=0;
            for(var item:input.items()) for(var source:item.sources()) {
                sourceChars+=source.content().codePointCount(0,source.content().length());
                if(sourceChars>MAX_CONTEXT_CHARS) return failure("REVIEW_CONTEXT_LIMIT");
            }
            String body=json.writeValueAsString(input);
            if(body.codePointCount(0,body.length())>MAX_CONTEXT_CHARS) return failure("REVIEW_CONTEXT_LIMIT");
            var request=HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(150)).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            return BoundedHttpExchange.send(http,request,Duration.ofSeconds(150),2*1024*1024,response -> {
                if(response.statusCode()!=200) return failure("REVIEW_UNAVAILABLE");
                return json.readValue(response.body(),CompanyEvidenceReview.Result.class);
            });
        } catch(InterruptedException e) { Thread.currentThread().interrupt();return failure("REVIEW_INTERRUPTED"); }
        catch(Exception e) {
            var cause=e;while(cause.getCause() instanceof Exception next) cause=next;
            return failure(cause instanceof java.util.concurrent.TimeoutException || cause instanceof java.net.http.HttpTimeoutException
                    ?"REVIEW_TIMEOUT":"INVALID_REVIEW_OUTPUT");
        }
    }
    private CompanyEvidenceReview.Result failure(String code) {
        return new CompanyEvidenceReview.Result(List.of(),code);
    }
}
