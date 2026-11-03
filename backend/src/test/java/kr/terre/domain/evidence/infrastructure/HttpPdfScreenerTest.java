package kr.terre.domain.evidence.infrastructure;

import static org.assertj.core.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import kr.terre.domain.evidence.model.PdfAnalysis;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class HttpPdfScreenerTest {
    private HttpServer server;
    private HttpPdfScreener client;
    private final ObjectMapper json=new ObjectMapper();
    private final String version="gms-responses:gpt-6-luna:pdf-evidence-v3";
    private int status=200;
    private String response;
    private final AtomicReference<String> protocol=new AtomicReference<>();
    private final AtomicReference<String> body=new AtomicReference<>();

    @BeforeEach void prepare() throws Exception {
        response=json.writeValueAsString(new PdfAnalysis.Result(PdfAnalysis.Status.NO_EVIDENCE,version,1,List.of(),List.of(),null));
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/screen",exchange -> {
            protocol.set(exchange.getProtocol());
            body.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] bytes=response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status,bytes.length);
            try(var out=exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        client=new HttpPdfScreener(json,"http://127.0.0.1:"+server.getAddress().getPort(),"gpt-6-luna");
    }
    @AfterEach void close() { server.stop(0); }

    @Test void 현재_항목_정의를_HTTP_1_1로_보내고_근거없음을_보존한다() {
        var result=call();
        assertThat(result.status()).isEqualTo(PdfAnalysis.Status.NO_EVIDENCE);
        assertThat(protocol.get()).isEqualTo("HTTP/1.1");
        assertThat(json.readTree(body.get()).at("/indicators/0/id").asLong()).isEqualTo(31);
        assertThat(json.readTree(body.get()).at("/indicators/0/requirements").asString()).isEqualTo("required");
    }
    @Test void 다른_항목_후보를_응답하면_거부한다() {
        response=json.writeValueAsString(new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,
                List.of(new PdfAnalysis.Candidate(999,1,"quote","quote",PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of())),List.of(),null));
        assertThat(call().errorCode()).isEqualTo("INVALID_ANALYZER_OUTPUT");
    }
    @Test void 다른_분석기_버전이면_거부한다() {
        response=response.replace(version,"wrong-version");
        assertThat(call().errorCode()).isEqualTo("INVALID_ANALYZER_OUTPUT");
    }
    @Test void 오류_본문은_사용자_응답에_싣지_않는다() {
        status=500;response="private original / secret key";
        var result=call();
        assertThat(result.status()).isEqualTo(PdfAnalysis.Status.FAILED);
        assertThat(result.errorCode()).isEqualTo("ANALYZER_UNAVAILABLE");
        assertThat(json.writeValueAsString(result)).doesNotContain("private","secret");
    }
    @Test void 해석할_수_없는_응답은_실패다() {
        response="not JSON";
        assertThat(call().status()).isEqualTo(PdfAnalysis.Status.FAILED);
        assertThat(call().errorCode()).isEqualTo("INVALID_ANALYZER_OUTPUT");
    }
    @Test void 과도한_응답은_실패다() {
        response="x".repeat(2*1024*1024+1);
        assertThat(call().errorCode()).isEqualTo("INVALID_ANALYZER_OUTPUT");
    }
    @Test void 미리보기_요청은_저장된_지문을_전달하고_원문_불일치는_비어_있다() {
        server.createContext("/screen/page",exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(404,-1);
            exchange.close();
        });
        String digest="a".repeat(64);
        assertThat(client.renderPage(Path.of("synthetic.pdf"),"synthetic.pdf",1,digest)).isEmpty();
        assertThat(json.readTree(body.get()).get("expectedSha256").asString()).isEqualTo(digest);
        client.renderPage(Path.of("synthetic.pdf"),"synthetic.pdf",1,null);
        assertThat(json.readTree(body.get()).has("expectedSha256")).isFalse();
    }
    private PdfAnalysis.Result call() {
        return client.analyze(Path.of("synthetic.pdf"),"synthetic.pdf",
                List.of(new PdfAnalysis.Definition(31,"TNFD","CODE","name","required","text",false)));
    }
}
