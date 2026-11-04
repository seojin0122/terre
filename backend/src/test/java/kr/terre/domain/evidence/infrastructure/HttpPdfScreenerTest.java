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
    private final String version="gms-responses:gpt-6-luna:pdf-evidence-v10";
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
    @Test void 재시도는_저장된_단위와_OCR_후보를_전달한다() {
        var candidate = new PdfAnalysis.Candidate(31, 1, "OCR value", "OCR value", PdfAnalysis.StatementKind.DOCUMENTED,
                null, null, List.of(), PdfAnalysis.EvidenceType.OCR, List.of(), List.of(),
                List.of(List.of(0.1, 0.2, 0.3, 0.4)));
        var unit = new PdfAnalysis.AnalysisUnit(1, 1, List.of(31L), PdfAnalysis.UnitStatus.FAILED, "UNGROUNDED_CANDIDATE", 2);
        response=json.writeValueAsString(new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,version,1,
                List.of(candidate),List.of(),null,List.of(unit)));
        var result=client.analyze(Path.of("synthetic.pdf"),"synthetic.pdf",
                List.of(new PdfAnalysis.Definition(31,"TNFD","CODE","name","required","text",false)),
                new PdfAnalysis.Resume(List.of(candidate),List.of(unit)));
        assertThat(result.status()).isEqualTo(PdfAnalysis.Status.PARTIAL);
        assertThat(result.candidates().get(0).ocrRegions()).containsExactly(List.of(0.1,0.2,0.3,0.4));
        assertThat(json.readTree(body.get()).at("/resume/units/0/errorCode").asString()).isEqualTo("UNGROUNDED_CANDIDATE");
        assertThat(json.readTree(body.get()).at("/resume/units/0/attempts").asInt()).isEqualTo(2);
        assertThat(json.readTree(body.get()).at("/resume/candidates/0/evidenceType").asString()).isEqualTo("OCR");
    }

    @Test void 요청하지_않은_지표의_처리_단위는_거부한다() {
        response=json.writeValueAsString(new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,version,1,
                List.of(),List.of(),null,List.of(new PdfAnalysis.AnalysisUnit(1,1,List.of(999L),
                    PdfAnalysis.UnitStatus.FAILED,"FAILED"))));
        assertThat(call().errorCode()).isEqualTo("INVALID_ANALYZER_OUTPUT");
    }

    @Test void 이전_응답의_누락_후보필드와_단위_시도수는_복원하고_재시도에도_같다() {
        var candidate = new PdfAnalysis.Candidate(31,1,"legacy text","legacy text",
                PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of());
        var unit = new PdfAnalysis.AnalysisUnit(1,1,List.of(31L),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT");
        var legacy = (tools.jackson.databind.node.ObjectNode) json.valueToTree(new PdfAnalysis.Result(
                PdfAnalysis.Status.PARTIAL,version,1,List.of(candidate),List.of(),null,List.of(unit)));
        ((tools.jackson.databind.node.ObjectNode) legacy.at("/units/0")).remove("attempts");
        ((tools.jackson.databind.node.ObjectNode) legacy.at("/candidates/0"))
                .remove(List.of("evidenceType","visualEvidence","visualRanges","ocrRegions"));
        response = json.writeValueAsString(legacy);

        var first = call();
        assertThat(first.status()).isEqualTo(PdfAnalysis.Status.PARTIAL);
        assertThat(first.candidates()).containsExactly(candidate);
        assertThat(first.units()).containsExactly(unit);
        var retried = client.analyze(Path.of("synthetic.pdf"),"synthetic.pdf",
                List.of(new PdfAnalysis.Definition(31,"TNFD","CODE","name","required","text",false)),
                new PdfAnalysis.Resume(first.candidates(),first.units()));
        assertThat(retried).isEqualTo(first);
        assertThat(json.readTree(body.get()).at("/resume/units/0/attempts").asInt()).isZero();
        assertThat(json.readTree(body.get()).at("/resume/candidates/0/evidenceType").asString()).isEqualTo("TEXT");
        assertThat(json.readTree(body.get()).at("/resume/candidates/0/visualRanges").size()).isZero();
    }

    @Test void 잘못된_단위_JSON은_도메인_매핑에서_검증하고_정상_후보로_읽지_않는다() {
        response = "{\"status\":\"PARTIAL\",\"extractor\":\"" + version + "\",\"pageCount\":1,"
                + "\"candidates\":[],\"warnings\":[],\"errorCode\":null,\"units\":[{\"firstPage\":1,\"lastPage\":1,"
                + "\"indicatorIds\":null,\"status\":\"FAILED\",\"errorCode\":\"ANALYSIS_TIMEOUT\"}]}";
        assertThat(call().errorCode()).isEqualTo("INVALID_ANALYZER_OUTPUT");
    }

    @Test void 재시도_범위는_정밀도를_보존한_문자열로_보내고_숫자_표현이_달라도_같은_후보다() {
        String quote="BOD 1.20 ~ 12345678901234.12345678 mg/L";
        var range=new PdfAnalysis.VisualRange("BOD",new java.math.BigDecimal("1.20"),
                new java.math.BigDecimal("12345678901234.12345678"),"mg/L","2024년",1,
                List.of(0.1,0.2,0.3,0.4),PdfAnalysis.RangeStatus.OCR_MATCHED);
        var candidate=new PdfAnalysis.Candidate(31,1,quote,quote,PdfAnalysis.StatementKind.DOCUMENTED,
                "2024년",null,List.of(),PdfAnalysis.EvidenceType.OCR,List.of(),List.of(range),
                List.of(List.of(0.1,0.2,0.3,0.4)));
        var unit=new PdfAnalysis.AnalysisUnit(1,1,List.of(31L),PdfAnalysis.UnitStatus.FAILED,"UNGROUNDED_CANDIDATE");
        response=json.writeValueAsString(new PdfAnalysis.Result(PdfAnalysis.Status.PARTIAL,version,1,
                List.of(candidate),List.of(),null,List.of(unit)))
                .replace("\"lowerBound\":1.2", "\"lowerBound\":\"1.2000\"")
                .replace("\"upperBound\":12345678901234.12345678", "\"upperBound\":\"12345678901234.12345678\"");
        var result=client.analyze(Path.of("synthetic.pdf"),"synthetic.pdf",
                List.of(new PdfAnalysis.Definition(31,"TNFD","CODE","name","required","text",false)),
                new PdfAnalysis.Resume(List.of(candidate),List.of(unit)));
        assertThat(result.candidates()).containsExactly(candidate);
        assertThat(result.candidates().get(0).quote()).isEqualTo(quote);
        var sent=json.readTree(body.get()).at("/resume/candidates/0/visualRanges/0");
        assertThat(sent.get("lowerBound").isString()).isTrue();
        assertThat(sent.get("lowerBound").asString()).isEqualTo("1.2");
        assertThat(sent.get("upperBound").isString()).isTrue();
        assertThat(sent.get("upperBound").asString()).isEqualTo("12345678901234.12345678");
        assertThat(json.readTree(body.get()).at("/resume/candidates/0/quote").asString()).isEqualTo(quote);
        assertThat(json.readTree(json.writeValueAsString(candidate)).at("/visualRanges/0/lowerBound").isNumber()).isTrue();
    }

    @Test void 본문_범위_제안을_HTTP_응답에서_보존한다() {
        var range=new PdfAnalysis.VisualRange("BOD",new java.math.BigDecimal("1.20"),new java.math.BigDecimal("4.50"),
                "mg/L",null,1,null,PdfAnalysis.RangeStatus.REVIEW_REQUIRED);
        var candidate=new PdfAnalysis.Candidate(31,1,"BOD 1.20~4.50 mg/L","BOD 1.20~4.50 mg/L",
                PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of(),PdfAnalysis.EvidenceType.TEXT,List.of(),List.of(range));
        response=json.writeValueAsString(new PdfAnalysis.Result(PdfAnalysis.Status.SUCCEEDED,version,1,
                List.of(candidate),List.of(),null));
        assertThat(call().candidates()).containsExactly(candidate);
        response=response.replace("\"status\":\"REVIEW_REQUIRED\"", "\"status\":\"OCR_MATCHED\"")
                .replace("\"period\":null", "\"period\":\"2024년\"")
                .replace("\"region\":null", "\"region\":[0.1,0.2,0.3,0.4]");
        assertThat(call().errorCode()).isEqualTo("INVALID_ANALYZER_OUTPUT");
    }

    private PdfAnalysis.Result call() {
        return client.analyze(Path.of("synthetic.pdf"),"synthetic.pdf",
                List.of(new PdfAnalysis.Definition(31,"TNFD","CODE","name","required","text",false)));
    }
}
