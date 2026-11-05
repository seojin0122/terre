package kr.terre.global.storage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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
		// 크기 상한은 올릴 때 이미 걸렀다. 우리 저장소에서 나온 파일이라 여기서 다시 막지 않는다
		return FileDigest.sha256(path, Long.MAX_VALUE);
	}

	@Override
	public Stored save(long orgId, String extension, InputStream content) throws IOException {
		String key = orgId + "/" + UUID.randomUUID() + "." + extension;
		MessageDigest digest = FileDigest.newDigest();
		byte[] buffer = new byte[partSize];

		// 1) 조각 하나 분량을 먼저 읽는다. 거기서 끝나면 멀티파트를 쓰지 않는다(작은 파일이 대부분이다)
		int first = fill(content, buffer);
		if (first < partSize) {
			digest.update(buffer, 0, first);
			s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentLength((long) first).build(),
					RequestBody.fromInputStream(new ByteArrayInputStream(buffer, 0, first), first));
			return new Stored(key, FileDigest.hex(digest), first);
		}

		// 2) 큰 파일은 조각으로 나눠 올린다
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
			return cached.map(S3AttachmentStore::copyOf);
		}
		try (ResponseInputStream<GetObjectResponse> object = s3.getObject(
				GetObjectRequest.builder().bucket(bucket).key(storageKey).build())) {
			return Optional.of(copyOf(cache.put(storageKey, object)));
		} catch (NoSuchKeyException e) {
			return Optional.empty();
		} catch (IOException | RuntimeException e) {
			// 열지 못하면 "없는 것"으로 본다. 다른 기업 파일이 있는지 알려 주지 않는다
			log.warn("첨부 파일을 열지 못했습니다 key={}", storageKey, e);
			return Optional.empty();
		}
	}

	/**
	 * 캐시에 받아 둔 사본. close 는 아무것도 하지 않는다.
	 *
	 * <p>응답을 다 보내기 전에 지워지면 안 되고, 같은 파일을 곧 다시 읽는 일이 잦다(분석은 쪽 단위로
	 * 여러 번 연다). 그래서 사본 수거는 close 가 아니라 캐시의 용량 정리가 맡는다.
	 */
	private static LocalCopy copyOf(Path path) {
		return new LocalCopy() {

			@Override
			public Path path() {
				return path;
			}

			@Override
			public void close() {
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
		int filled = 0;
		while (filled < buffer.length) {
			int read = in.read(buffer, filled, buffer.length - filled);
			if (read == -1) {
				break;
			}
			filled += read;
		}
		return filled;
	}
}
