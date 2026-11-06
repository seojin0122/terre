package kr.terre.domain.evidence.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import kr.terre.domain.evidence.application.UploadService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.storage.AttachmentStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class UploadDownloadLifecycleTest {
    @TempDir Path dir;
    @RestController static class Route {
        private final UploadController controller;
        Route(UploadController controller){this.controller=controller;}
        @GetMapping("/file") ResponseEntity<Resource> file(){
            return controller.file(new Actor(1,MemberRole.CORP,7L),9);
        }
    }

    @Test void 정상_단일복수_Range_416_HEAD_응답은_요청마다_사본을_한번_반납한다() throws Exception {
        Path path=Files.writeString(dir.resolve("synthetic.pdf"),"0123456789");
        AtomicInteger closes=new AtomicInteger();
        UploadService uploads=mock(UploadService.class);
        when(uploads.download(any(),eq(9L))).thenAnswer(i->new UploadService.Download(copy(path,closes),"synthetic.pdf","application/pdf"));
        var mvc=MockMvcBuilders.standaloneSetup(new Route(new UploadController(uploads))).build();
        assertThat(mvc.perform(get("/file")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).isEqualTo("0123456789");
        assertThat(closes).hasValue(1);
        assertThat(mvc.perform(get("/file").header("Range","bytes=0-2")).andExpect(status().isPartialContent()).andReturn().getResponse().getContentAsString()).isEqualTo("012");
        assertThat(closes).hasValue(2);
        var ranges=mvc.perform(get("/file").header("Range","bytes=0-1,8-9")).andExpect(status().isPartialContent()).andReturn().getResponse();
        assertThat(ranges.getContentType()).startsWith("multipart/byteranges");
        assertThat(ranges.getContentAsString()).contains("Content-Range: bytes 0-1/10","Content-Range: bytes 8-9/10");
        assertThat(closes).hasValue(3);
        mvc.perform(get("/file").header("Range","bytes=20-30")).andExpect(status().isRequestedRangeNotSatisfiable());
        assertThat(closes).hasValue(4);
        mvc.perform(head("/file")).andExpect(status().isOk());
        assertThat(closes).hasValue(5);
    }

    @Test void 파일_응답_작성에_실패해도_사본을_반납한다() throws Exception {
        Path missing=dir.resolve("missing.pdf");
        AtomicInteger closes=new AtomicInteger();
        UploadService uploads=mock(UploadService.class);
        when(uploads.download(any(),eq(9L))).thenReturn(new UploadService.Download(copy(missing,closes),"missing.pdf","application/pdf"));
        var mvc=MockMvcBuilders.standaloneSetup(new Route(new UploadController(uploads))).build();
        assertThatThrownBy(()->mvc.perform(get("/file"))).isInstanceOf(Exception.class);
        assertThat(closes).hasValue(1);
    }
    private AttachmentStore.LocalCopy copy(Path path,AtomicInteger closes){
        return new AttachmentStore.LocalCopy(){
            @Override public Path path(){return path;}
            @Override public void close(){closes.incrementAndGet();}
        };
    }
}
