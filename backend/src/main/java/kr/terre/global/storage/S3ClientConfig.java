package kr.terre.global.storage;

import java.net.URI;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyExistsException;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** S3 호환 저장소에 붙는 클라이언트. terre.storage.kind=object 일 때만 만든다. */
@Slf4j
@Configuration
@ConditionalOnProperty(name = "terre.storage.kind", havingValue = "object")
class S3ClientConfig {

	@Bean(destroyMethod = "close")
	S3Client s3Client(ObjectStorageProperties properties) {
		return S3Client.builder()
				.endpointOverride(URI.create(properties.endpoint()))
				.region(Region.of(properties.region()))
				.credentialsProvider(StaticCredentialsProvider.create(
						AwsBasicCredentials.create(properties.accessKey(), properties.secretKey())))
				// 자체 호스팅은 <주소>/<버킷>/<키> 형태를 쓴다. 가상 호스트 방식은 DNS 가 필요하다
				.forcePathStyle(properties.pathStyleAccess())
				// 동기 클라이언트. 비동기(Netty)는 direct buffer 가 힙 밖에서 늘어 컨테이너가 죽는다
				.httpClientBuilder(ApacheHttpClient.builder())
				// SDK 가 기본으로 붙이는 체크섬 헤더를 S3 호환 서버가 거절하는 일이 있다.
				// 규격이 요구할 때만 붙인다(멀티파트는 어차피 붙는다)
				.requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
				.build();
	}

	/**
	 * 버킷이 없으면 만든다. 배포가 {@code docker compose up} 한 번으로 끝나야 해서 수동 준비 단계를 두지 않는다.
	 *
	 * <p>이미 있으면 그대로 둔다. 만들지 못하면 서버를 띄우지 않는다. 버킷 없이 떠 봐야 첨부 업로드가
	 * 전부 실패하는데, 그 사실을 첫 업로드 때가 아니라 시작할 때 알아야 한다.
	 */
	@Bean
	ApplicationRunner storageBucketInitializer(S3Client s3, ObjectStorageProperties properties) {
		return args -> {
			try {
				s3.createBucket(CreateBucketRequest.builder().bucket(properties.bucket()).build());
				log.info("첨부 파일 버킷을 만들었습니다 bucket={}", properties.bucket());
			} catch (BucketAlreadyOwnedByYouException | BucketAlreadyExistsException e) {
				log.debug("첨부 파일 버킷이 이미 있습니다 bucket={}", properties.bucket());
			}
		};
	}
}
