package kr.terre.global.storage.infrastructure;

import kr.terre.global.storage.AttachmentStore;
import kr.terre.global.storage.ObjectStorageProperties;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Random;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyExistsException;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;

/**
 * 실제 S3 호환 저장소(RustFS)에 붙어 올리기 · 열기 · 지우기를 확인한다.
 *
 * <p>실행하려면 저장소가 떠 있어야 한다.
 * {@code docker compose --env-file .env up -d rustfs} 뒤에
 * {@code STORAGE_ENDPOINT · STORAGE_ACCESS_KEY · STORAGE_SECRET_KEY} 를 주고
 * {@code ./gradlew integrationTest} 로 돈다.
 */
@Tag("integration")
class S3AttachmentStoreIntegrationTest {

	private static final String BUCKET = "terre-test-" + System.currentTimeMillis();
	private static S3Client s3;

	@TempDir
	Path cacheDir;

	@BeforeAll
	static void connect() {
		s3 = S3Client.builder()
				.endpointOverride(URI.create(env("STORAGE_ENDPOINT", "http://localhost:9000")))
				.region(Region.of("us-east-1"))
				.credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(
						env("STORAGE_ACCESS_KEY", "rustfsadmin"), env("STORAGE_SECRET_KEY", "rustfsadmin"))))
				.forcePathStyle(true)
				.httpClientBuilder(ApacheHttpClient.builder())
				.requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
				.build();
		try {
			s3.createBucket(CreateBucketRequest.builder().bucket(BUCKET).build());
		} catch (BucketAlreadyOwnedByYouException | BucketAlreadyExistsException e) {
			// 이미 있으면 그대로 쓴다
		}
	}

	@AfterAll
	static void disconnect() {
		if (s3 != null) {
			s3.close();
		}
	}

	@Test
	void 조각보다_작은_파일을_올리고_열고_지운다() throws Exception {
		AttachmentStore store = store(DataSize.ofMegabytes(5));
		byte[] content = "%PDF-1.7\n작은 합성 근거".getBytes(java.nio.charset.StandardCharsets.UTF_8);

		var saved = store.save(7L, "pdf", new ByteArrayInputStream(content));

		assertThat(saved.storagePath()).startsWith("7/").endsWith(".pdf");
		assertThat(saved.sizeBytes()).isEqualTo(content.length);
		assertThat(saved.sha256()).isEqualTo(sha256(content));

		try (var opened = store.open(saved.storagePath()).orElseThrow()) {
			assertThat(Files.readAllBytes(opened.path())).isEqualTo(content);
			// 지문은 올릴 때 센 값과 같아야 한다(ETag 가 아니라 내용 해시를 쓴다)
			assertThat(store.fingerprint(opened.path())).isEqualTo(saved.sha256());
		}

		store.delete(saved.storagePath());
		// 캐시에 남은 사본을 지워야 저장소에서 사라진 것을 확인할 수 있다
		Files.walk(cacheDir).filter(Files::isRegularFile).forEach(S3AttachmentStoreIntegrationTest::delete);
		assertThat(store.open(saved.storagePath())).isEmpty();
	}

	@Test
	void 머리_버퍼보다_크고_조각보다_작은_파일도_한_번에_올린다() throws Exception {
		// 머리 버퍼(1MiB)를 넘겨 조각 버퍼로 옮겨 담은 뒤, 조각(5MiB)을 못 채워 단일 PUT 으로 끝나는 구간.
		// 공시 PDF 가 가장 많이 들어오는 크기인데 다른 테스트가 지나지 않는다.
		// 옮겨 담을 때 오프셋이 어긋나면 지문이 바로 달라진다
		AttachmentStore store = store(DataSize.ofMegabytes(5));
		byte[] content = new byte[3 * 1024 * 1024];
		new Random(7).nextBytes(content);

		var saved = store.save(11L, "pdf", new ByteArrayInputStream(content));

		assertThat(saved.sizeBytes()).isEqualTo(content.length);
		assertThat(saved.sha256()).isEqualTo(sha256(content));
		try (var opened = store.open(saved.storagePath()).orElseThrow()) {
			assertThat(Files.readAllBytes(opened.path())).isEqualTo(content);
		}
		store.delete(saved.storagePath());
	}

	@Test
	void 머리_버퍼와_조각_경계에_딱_맞는_파일도_내용이_그대로다() throws Exception {
		// 경계값 둘: 정확히 머리 버퍼 크기(1MiB)와 정확히 조각 크기(5MiB).
		// 앞은 "더 읽을 게 없는데 조각 버퍼로 넘어가는" 경우, 뒤는 "조각 하나짜리 멀티파트"다
		AttachmentStore store = store(DataSize.ofMegabytes(5));

		for (int megabytes : new int[] { 1, 5 }) {
			byte[] content = new byte[megabytes * 1024 * 1024];
			new Random(megabytes).nextBytes(content);

			var saved = store.save(12L, "pdf", new ByteArrayInputStream(content));

			assertThat(saved.sizeBytes()).isEqualTo(content.length);
			assertThat(saved.sha256()).isEqualTo(sha256(content));
			try (var opened = store.open(saved.storagePath()).orElseThrow()) {
				assertThat(Files.readAllBytes(opened.path())).isEqualTo(content);
			}
			store.delete(saved.storagePath());
		}
	}

	@Test
	void 조각_여러_개로_나뉘는_파일도_내용과_지문이_그대로다() throws Exception {
		// 조각 5MiB × 2 보다 크게 만들어 멀티파트 경로를 지나게 한다
		AttachmentStore store = store(DataSize.ofMegabytes(5));
		byte[] content = new byte[12 * 1024 * 1024];
		new Random(42).nextBytes(content);

		var saved = store.save(9L, "pdf", new ByteArrayInputStream(content));

		assertThat(saved.sizeBytes()).isEqualTo(content.length);
		assertThat(saved.sha256()).isEqualTo(sha256(content));
		try (var opened = store.open(saved.storagePath()).orElseThrow()) {
			assertThat(Files.readAllBytes(opened.path())).isEqualTo(content);
		}
		store.delete(saved.storagePath());
	}

	@Test
	void 지운_뒤에는_캐시를_치우지_않아도_열리지_않는다() throws Exception {
		// 캐시를 테스트가 직접 청소하면 "삭제가 캐시를 무효화하는가"를 확인할 수 없다.
		// save -> open(캐시에 사본 생김) -> delete -> open 이 빈 값이어야 한다
		AttachmentStore store = store(DataSize.ofMegabytes(5));
		byte[] content = "%PDF-1.7 지운 뒤 확인".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		var saved = store.save(13L, "pdf", new ByteArrayInputStream(content));

		try (var opened = store.open(saved.storagePath()).orElseThrow()) {
			assertThat(Files.readAllBytes(opened.path())).isEqualTo(content);
		}
		store.delete(saved.storagePath());

		assertThat(store.open(saved.storagePath())).isEmpty();
		// 다른 키의 사본까지 날리면 안 된다
		var other = store.save(13L, "pdf", new ByteArrayInputStream(content));
		try (var opened = store.open(other.storagePath()).orElseThrow()) {
			assertThat(Files.readAllBytes(opened.path())).isEqualTo(content);
		}
		store.delete(other.storagePath());
	}

	@Test
	void 없는_키를_여러_번_지워도_문제가_없다() {
		AttachmentStore store = store(DataSize.ofMegabytes(5));
		String missing = "14/" + java.util.UUID.randomUUID() + ".pdf";

		store.delete(missing);
		store.delete(missing);

		assertThat(store.open(missing)).isEmpty();
	}

	@Test
	void 없는_키와_저장소_밖을_가리키는_키는_빈_값이다() {
		AttachmentStore store = store(DataSize.ofMegabytes(5));

		assertThat(store.open("7/" + java.util.UUID.randomUUID() + ".pdf")).isEmpty();
		assertThat(store.open("../바깥.pdf")).isEmpty();
		assertThat(store.open("/etc/passwd")).isEmpty();
		assertThat(store.open("")).isEmpty();
	}

	private AttachmentStore store(DataSize partSize) {
		return new S3AttachmentStore(s3, new ObjectStorageProperties(null, null, BUCKET, null, null, true,
				cacheDir, DataSize.ofGigabytes(1), partSize));
	}

	private static String sha256(byte[] content) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
	}

	private static void delete(Path path) {
		try {
			Files.deleteIfExists(path);
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	private static String env(String name, String fallback) {
		String value = System.getenv(name);
		return value == null || value.isBlank() ? fallback : value;
	}
}
