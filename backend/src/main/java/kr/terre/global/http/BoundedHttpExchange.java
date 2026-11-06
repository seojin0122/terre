package kr.terre.global.http;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/** 본문 수신·크기 제한·해석을 같은 기한에 포함하고, 중단 시 HTTP 구독도 취소한다. */
public final class BoundedHttpExchange {
    private BoundedHttpExchange() {}
    public static <T> T send(HttpClient client,HttpRequest request,Duration timeout,int maxBytes,
            Function<HttpResponse<byte[]>,T> decode) throws Exception {
        long deadline=System.nanoTime()+timeout.toNanos();
        var subscriber=new AtomicReference<Body>();
        var cancelled=new java.util.concurrent.atomic.AtomicBoolean();
        var exchange=client.sendAsync(request,info -> {
            var body=new Body(maxBytes);subscriber.set(body);if(cancelled.get()) body.cancel();return body;
        });
        var operation=exchange.thenApplyAsync(decode);
        try {
            return operation.get(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);
        } finally {
            // 정상 완료에서도 보관된 HTTP 리소스를 해제하며, 제한 초과·취소는 늦은 응답을 버린다.
            cancelled.set(true);operation.cancel(true);exchange.cancel(true);
            var body=subscriber.get();if(body!=null) body.cancel();
        }
    }
    public static final class TooLarge extends RuntimeException {}
    private static final class Body implements HttpResponse.BodySubscriber<byte[]> {
        private final int limit;
        private final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result=new CompletableFuture<>();
        private Flow.Subscription subscription;
        private Body(int limit) { this.limit=limit; }
        @Override public CompletionStage<byte[]> getBody() { return result; }
        @Override public synchronized void onSubscribe(Flow.Subscription value) {
            subscription=value;
            if(result.isDone()) value.cancel(); else value.request(1);
        }
        @Override public synchronized void onNext(List<ByteBuffer> buffers) {
            if(result.isDone()) return;
            for(var buffer:buffers) {
                if(buffer.remaining()>limit-bytes.size()) {
                    result.completeExceptionally(new TooLarge());subscription.cancel();return;
                }
                byte[] part=new byte[buffer.remaining()];buffer.get(part);bytes.writeBytes(part);
            }
            subscription.request(1);
        }
        @Override public synchronized void onError(Throwable error) { result.completeExceptionally(error); }
        @Override public synchronized void onComplete() { result.complete(bytes.toByteArray()); }
        synchronized void cancel() { result.cancel(true);if(subscription!=null) subscription.cancel(); }
    }
}
