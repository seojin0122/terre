package kr.terre.global.storage.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.global.storage.ObjectStorageProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

class S3AttachmentStoreLifecycleTest {
    @TempDir Path dir;

    @Test void 첫_캐시_루트가_없어도_원본을_열고_다시_사용한다() throws Exception {
        S3Client s3=mock(S3Client.class);
        when(s3.getObject(any(GetObjectRequest.class))).thenAnswer(i->body());
        var store=store(s3,dir.resolve("uploads/.cache"));
        try(var copy=store.open("7/a.pdf").orElseThrow()) {
            assertThat(Files.readString(copy.path())).isEqualTo("synthetic");
        }
        try(var copy=store.open("7/a.pdf").orElseThrow()) {
            assertThat(Files.readString(copy.path())).isEqualTo("synthetic");
        }
    }

    @Test void 원격_GET_응답_전_삭제가_끝나면_옛_내용을_다시_공개하지_않는다() throws Exception {
        S3Client s3=mock(S3Client.class);
        AtomicBoolean deleted=new AtomicBoolean();
        CountDownLatch getStarted=new CountDownLatch(1),deliver=new CountDownLatch(1);
        when(s3.getObject(any(GetObjectRequest.class))).thenAnswer(i->{
            if(deleted.get()) throw NoSuchKeyException.builder().statusCode(404).build();
            getStarted.countDown();
            if(!deliver.await(10,TimeUnit.SECONDS)) throw new AssertionError("GET scheduling timeout");
            return body();
        });
        when(s3.deleteObject(any(software.amazon.awssdk.services.s3.model.DeleteObjectRequest.class)))
                .thenAnswer(i->{deleted.set(true);return software.amazon.awssdk.services.s3.model.DeleteObjectResponse.builder().build();});
        var store=store(s3,dir);
        var executor=Executors.newSingleThreadExecutor();
        try {
            var pending=executor.submit(()->store.open("7/a.pdf"));
            assertThat(getStarted.await(10,TimeUnit.SECONDS)).isTrue();
            store.delete("7/a.pdf");
            deliver.countDown();
            var returned=pending.get(10,TimeUnit.SECONDS);
            returned.ifPresent(AttachmentStore.LocalCopy::close);
            assertThat(returned).isEmpty();
            assertThat(store.open("7/a.pdf")).isEmpty();
            assertThat(dir.resolve("7/a.pdf")).doesNotExist();
        } finally {deliver.countDown();executor.shutdownNow();}
    }

    @Test void 원격_스트림_close_실패로_반환하지_못한_사본도_반납한다() throws Exception {
        S3Client s3=mock(S3Client.class);
        InputStream content=new ByteArrayInputStream("synthetic".getBytes()) {
            @Override public void close() throws IOException {throw new IOException("synthetic close failure");}
        };
        when(s3.getObject(any(GetObjectRequest.class))).thenReturn(new ResponseInputStream<>(
                GetObjectResponse.builder().contentLength(9L).build(),AbortableInputStream.create(content)));
        var store=store(s3,dir);
        assertThat(store.open("7/a.pdf")).isEmpty();
        store.delete("7/a.pdf");
        assertThat(dir.resolve("7/a.pdf")).doesNotExist();
    }

    private S3AttachmentStore store(S3Client s3,Path cache) {
        return new S3AttachmentStore(s3,new ObjectStorageProperties(null,null,"synthetic",null,null,true,
                cache,DataSize.ofMegabytes(1),DataSize.ofMegabytes(5)));
    }
    private ResponseInputStream<GetObjectResponse> body() {
        return new ResponseInputStream<>(GetObjectResponse.builder().contentLength(9L).build(),
                AbortableInputStream.create(new ByteArrayInputStream("synthetic".getBytes())));
    }
}
