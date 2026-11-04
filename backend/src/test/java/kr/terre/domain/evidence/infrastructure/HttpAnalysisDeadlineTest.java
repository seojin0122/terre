package kr.terre.domain.evidence.infrastructure;

import static org.assertj.core.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import kr.terre.domain.evidence.model.PdfAnalysis;
import org.junit.jupiter.api.*;
import tools.jackson.databind.ObjectMapper;

class HttpAnalysisDeadlineTest {
    private final String payload="{\"status\":\"NO_EVIDENCE\",\"extractor\":\"gms-responses:gpt-6-luna:pdf-evidence-v10\",\"pageCount\":1,\"candidates\":[],\"warnings\":[],\"errorCode\":null}";
    private HttpServer server;
    private ExecutorService executor;
    private HttpPdfScreener client;
    private final CountDownLatch release=new CountDownLatch(1);
    private final AtomicBoolean disconnected=new AtomicBoolean();
    private String mode="normal";
    @BeforeEach void setup() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        executor=Executors.newCachedThreadPool();server.setExecutor(executor);
        server.createContext("/screen",exchange -> {
            try {
                exchange.getRequestBody().readAllBytes();
                if(mode.equals("headers")) release.await(3,TimeUnit.SECONDS);
                exchange.sendResponseHeaders(200,0);
                var out=exchange.getResponseBody();
                if(mode.equals("stall")) { out.write('{');out.flush();release.await(3,TimeUnit.SECONDS); }
                if(mode.equals("trickle")) {
                    for(int n=0;n<100;n++) { out.write(' ');out.flush();Thread.sleep(25); }
                }
                out.write(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8));out.flush();
                if(!mode.equals("normal")) {
                    for(int n=0;n<100;n++) { out.write(new byte[65536]);out.flush(); }
                }
            } catch(IOException e) { disconnected.set(true); }
            catch(InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.start();
        client=new HttpPdfScreener(new ObjectMapper(),"http://127.0.0.1:"+server.getAddress().getPort(),"gpt-6-luna",Duration.ofMillis(600));
    }
    @AfterEach void close() throws Exception {
        release.countDown();server.stop(0);executor.shutdownNow();executor.awaitTermination(2,TimeUnit.SECONDS);
    }
    private PdfAnalysis.Result call() { return client.analyze(Path.of("synthetic.pdf"),"synthetic.pdf",List.of(new PdfAnalysis.Definition(1,"TEST","A","A","needed","file",false))); }
    private void timeout(String behavior) throws Exception {
        mode=behavior;
        long start=System.nanoTime();
        var result=call();
        assertThat(result.status()).isEqualTo(PdfAnalysis.Status.FAILED);
        assertThat(result.errorCode()).isEqualTo("ANALYSIS_TIMEOUT");
        assertThat(Duration.ofNanos(System.nanoTime()-start)).isLessThan(Duration.ofSeconds(2));
        release.countDown();
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
        while(!disconnected.get() && System.nanoTime()<deadline) Thread.sleep(10);
        assertThat(disconnected).isTrue();
        // 기한 뒤 정상 JSON이 도착하더라도 이미 반환한 결과가 성공으로 바뀌지 않는다.
        assertThat(result.status()).isEqualTo(PdfAnalysis.Status.FAILED);
    }
    @Test void 헤더와_첫바이트_뒤에_멈춘_본문도_전체_기한을_지킨다() throws Exception { timeout("stall"); }
    @Test void 조금씩_계속_오는_본문도_전체_기한을_지킨다() throws Exception { timeout("trickle"); }
    @Test void 헤더가_늦어도_기한내에_취소한다() throws Exception { timeout("headers"); }
    @Test void 기한내_정상_본문은_성공한다() {
        client=new HttpPdfScreener(new ObjectMapper(),"http://127.0.0.1:"+server.getAddress().getPort(),"gpt-6-luna",Duration.ofSeconds(2));
        assertThat(call().status()).isEqualTo(PdfAnalysis.Status.NO_EVIDENCE);
    }
}
