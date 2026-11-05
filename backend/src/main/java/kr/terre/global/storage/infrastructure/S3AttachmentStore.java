package kr.terre.global.storage.infrastructure;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.global.storage.FileDigest;
import kr.terre.global.storage.ObjectStorageProperties;
import kr.terre.global.storage.StorageKeys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;

/**
 * 첨부 파일을 S3 호환 오브젝트 스토리지에 두는 구현. 지금 가리키는 곳은 RustFS 다.
 *
 * <p>S3 API 만 쓰고 구현체 전용 기능에 기대지 않는다. ETag 도 지문으로 쓰지 않는다. 멀티파트로
 * 올리면 ETag 가 내용 해시가 아니고 규칙도 구현마다 달라, 올릴 때 직접 센 SHA-256 을 쓴다.
 *
 * <p>큰 파일을 메모리에 올리지 않는다. 조각 크기(기본 16MiB)만큼만 읽어 바로 올리므로, 500MiB
 * 파일을 올려도 힙 사용은 조각 하나 분량이다. 내려받기는 캐시를 거친다({@link LocalFileCache}).
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "terre.storage.kind", havingValue = "object")
class S3AttachmentStore implements AttachmentStore {

	private final S3Client s3;
	private final String bucket;
	private final int partSize;
	private final LocalFileCache cache;

	S3AttachmentStore(S3Client s3, ObjectStorageProperties properties) {
		this.s3 = s3;
		this.bucket = properties.bucket();
		this.partSize = (int) properties.partSize().toBytes();
		this.cache = new LocalFileCache(properties.cacheDir(), properties.cacheMaxSize().toBytes());
	}

	@Override
	public String fingerprint(Path path) throws IOException {
		// 상한은 포트가 정한다. local 구현과 달라지면 같은 파일이 한쪽에서만 분석된다
		return FileDigest.sha256(path, MAX_FINGERPRINT_BYTES);
	}

	/**
	 * 작은 파일을 가려내려고 먼저 읽어 보는 크기.
	 *
	 * <p>첨부 대부분은 몇 MiB 안쪽이다. 처음부터 조각 크기(기본 16MiB)로 버퍼를 잡으면 5KB 파일
	 * 하나에도 16MiB 가 잡혀, 동시 업로드가 늘면 힙(약 1.2GB)이 출렁인다.
	 */
	private static final int SMALL_BUFFER = 1024 * 1024;

	@Override
	public Stored save(long orgId, String extension, InputStream content) throws IOException {
		String key = orgId + "/" + UUID.randomUUID() + "." + extension;
		MessageDigest digest = FileDigest.newDigest();

		// 1) 작은 버퍼로 먼저 읽어 본다. 거기서 끝나면 멀티파트도, 큰 버퍼도 쓰지 않는다.
		//    조각보다 크게 잡지 않는다. 설정이 바뀌어 조각이 1MiB 보다 작아져도 아래 복사가 넘치지 않게 한다
		int headSize = Math.min(SMALL_BUFFER, partSize);
		byte[] small = new byte[headSize];
		int head = fill(content, small);
		if (head < headSize) {
			digest.update(small, 0, head);
			s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentLength((long) head).build(),
					RequestBody.fromInputStream(new ByteArrayInputStream(small, 0, head), head));
			return new Stored(key, FileDigest.hex(digest), head);
		}

		// 2) 더 있으면 그때 조각 버퍼를 잡고, 먼저 읽은 앞부분을 옮겨 담아 이어 읽는다
		byte[] buffer = new byte[partSize];
		System.arraycopy(small, 0, buffer, 0, head);
		small = null;
		int first = head + fill(content, buffer, head);
		if (first < partSize) {
			digest.update(buffer, 0, first);
			s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentLength((long) first).build(),
					RequestBody.fromInputStream(new ByteArrayInputStream(buffer, 0, first), first));
			return new Stored(key, FileDigest.hex(digest), first);
		}

		// 3) 조각 하나를 넘으면 나눠 올린다
		String uploadId = s3.createMultipartUpload(
				CreateMultipartUploadRequest.builder().bucket(bucket).key(key).build()).uploadId();
		try {
			List<CompletedPart> parts = new ArrayList<>();
			long total = 0;
			int read = first;
			for (int number = 1; read > 0; number++) {
				digest.update(buffer, 0, read);
				total += read;
				String eTag = s3.uploadPart(
						UploadPartRequest.builder().bucket(bucket).key(key).uploadId(uploadId)
								.partNumber(number).contentLength((long) read).build(),
						RequestBody.fromInputStream(new ByteArrayInputStream(buffer, 0, read), read)).eTag();
				parts.add(CompletedPart.builder().partNumber(number).eTag(eTag).build());
				read = fill(content, buffer);
			}
			s3.completeMultipartUpload(CompleteMultipartUploadRequest.builder().bucket(bucket).key(key)
					.uploadId(uploadId)
					.multipartUpload(CompletedMultipartUpload.builder().parts(parts).build()).build());
			return new Stored(key, FileDigest.hex(digest), total);
		} catch (IOException | RuntimeException failure) {
			// 끝내지 못한 멀티파트는 올린 조각이 그대로 용량을 먹는다. 반드시 치운다
			abort(key, uploadId, failure);
			throw failure;
		}
	}

	@Override
	public void delete(String storageKey) {
		if (!StorageKeys.isValid(storageKey)) {
			return;
		}
		try {
			s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(storageKey).build());
			// 원본을 지웠으면 사본도 치운다. 안 그러면 지운 파일이 캐시에서 계속 열린다
			cache.evict(storageKey);
		} catch (S3Exception e) {
			// 지우지 못해도 요청 결과는 바꾸지 않는다. 남은 객체는 로그로 알 수 있게 한다
			log.warn("첨부 파일을 지우지 못했습니다 key={}", storageKey, e);
		}
	}

	@Override
	public Optional<LocalCopy> open(String storageKey) {
		if (!StorageKeys.isValid(storageKey)) {
			return Optional.empty();
		}
		Optional<Path> cached = cache.find(storageKey);
		if (cached.isPresent()) {
			return cached.map(this::copyOf);
		}
		try (ResponseInputStream<GetObjectResponse> object = s3.getObject(
				GetObjectRequest.builder().bucket(bucket).key(storageKey).build())) {
			Path path = cache.put(storageKey, object);
			// 내려받는 사이에 지워졌을 수 있다. 그대로 두면 지운 파일이 캐시에서 계속 열린다.
			// 받은 뒤 한 번 더 확인하면 "삭제가 먼저 끝난" 경우와 "삭제가 나중에 오는" 경우가 모두 막힌다
			// (나중에 오는 삭제는 delete() 가 이 사본을 치운다)
			if (!existsRemote(storageKey)) {
				cache.evict(storageKey);
				return Optional.empty();
			}
			return Optional.of(copyOf(path));
		} catch (NoSuchKeyException e) {
			cache.evict(storageKey);
			return Optional.empty();
		} catch (IOException | RuntimeException e) {
			// 열지 못하면 "없는 것"으로 본다. 다른 기업 파일이 있는지 알려 주지 않는다
			log.warn("첨부 파일을 열지 못했습니다 key={}", storageKey, e);
			return Optional.empty();
		}
	}

	/** 저장소에 객체가 아직 있는지. 내용은 받지 않고 머리만 본다. */
	private boolean existsRemote(String storageKey) {
		try {
			s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(storageKey).build());
			return true;
		} catch (NoSuchKeyException e) {
			return false;
		} catch (S3Exception e) {
			// 404 는 NoSuchKey 로 오지 않는 구현도 있다
			return e.statusCode() != 404;
		}
	}

	/**
	 * 캐시에 받아 둔 사본. 여는 동안 정리 대상에서 빼고, 닫을 때 놓아 준다.
	 *
	 * <p>쓰는 중에 용량 정리가 지워 버리면, 원본이 멀쩡한데도 분석 뒤 지문이 FILE_UNAVAILABLE 이
	 * 되거나 페이지 조회가 실패한다. 시간 유예로는 막을 수 없어서(분석은 900초까지) 사용자 수로 센다.
	 *
	 * <p>여러 번 닫아도 한 번만 놓아 준다. 호출부가 try-with-resources 와 finally 를 겹쳐 쓸 수 있다.
	 */
	private LocalCopy copyOf(Path path) {
		cache.acquire(path);
		AtomicBoolean released = new AtomicBoolean();
		return new LocalCopy() {

			@Override
			public Path path() {
				return path;
			}

			@Override
			public void close() {
				if (released.compareAndSet(false, true)) {
					cache.release(path);
				}
			}
		};
	}

	private void abort(String key, String uploadId, Throwable failure) {
		try {
			s3.abortMultipartUpload(AbortMultipartUploadRequest.builder()
					.bucket(bucket).key(key).uploadId(uploadId).build());
		} catch (RuntimeException cleanupFailure) {
			// 정리 실패가 처음 발생한 업로드 오류를 덮지 않게 한다
			failure.addSuppressed(cleanupFailure);
			log.warn("중단한 멀티파트 업로드를 치우지 못했습니다 key={} uploadId={}", key, uploadId, cleanupFailure);
		}
	}

	/** 버퍼가 다 차거나 입력이 끝날 때까지 읽는다. 한 번의 read 가 조금만 주는 경우를 메운다. */
	private static int fill(InputStream in, byte[] buffer) throws IOException {
		return fill(in, buffer, 0);
	}

	/**
	 * {@code offset} 부터 버퍼를 채운다.
	 *
	 * @return 이번에 더 읽은 바이트 수(채워진 총량이 아니다)
	 */
	private static int fill(InputStream in, byte[] buffer, int offset) throws IOException {
		int filled = offset;
		while (filled < buffer.length) {
			int read = in.read(buffer, filled, buffer.length - filled);
			if (read == -1) {
				break;
			}
			filled += read;
		}
		return filled - offset;
	}
}
