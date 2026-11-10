package kr.terre.renewal.docai;

import com.sun.net.httpserver.HttpServer;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.renewal.RenewalProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Synthetic loopback screening endpoint; no model or shared store is accessed. */
class DocStorageBridgeTest {
    @TempDir Path dir;

    @Test void opaqueObjectKeyIsOpenedAndHeldForRequestThenClosed() throws Exception {
        var store=mock(AttachmentStore.class);
        var local=mock(AttachmentStore.LocalCopy.class);
        when(local.path()).thenReturn(dir.resolve("synthetic.pdf"));
        when(store.open("7/object.pdf")).thenReturn(Optional.of(local));
        AtomicReference<String> body=new AtomicReference<>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/renewal-doc/inspect",e -> {
            body.set(new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] answer="{\"pageCount\":1,\"pages\":[]}".getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(200,answer.length); e.getResponseBody().write(answer);e.close();
        });
        server.start();
        try {
            var mapper=new ObjectMapper();
            var props=new RenewalProperties(dir.toString(),"http://127.0.0.1:"+server.getAddress().getPort(),"test",false,"");
            var client=new DocScreeningClient(props,mapper,store);
            assertEquals("7/object.pdf",client.relative("7/object.pdf"));
            assertEquals(1,client.inspect("7/object.pdf","a".repeat(64)).path("pageCount").asInt());
            assertEquals(local.path().toAbsolutePath().toString(),mapper.readTree(body.get()).path("filePath").asString());
            verify(local).close();
            verify(store,never()).delete(anyString());
        } finally {server.stop(0);}
    }

    @Test void missingStoredObjectIsAnErrorNotAnEmptySuccessfulAnalysis() {
        var store=mock(AttachmentStore.class);
        when(store.open("7/missing.pdf")).thenReturn(Optional.empty());
        var client=new DocScreeningClient(new RenewalProperties(dir.toString(),"http://127.0.0.1:1","test",false,""),new ObjectMapper(),store);
        var error=assertThrows(DocScreeningClient.ScreeningFailure.class,()->client.inspect("7/missing.pdf","a".repeat(64)));
        assertEquals("FILE_UNAVAILABLE",error.code);
        assertEquals(404,error.status);
    }
}
