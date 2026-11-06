package kr.terre.global.storage;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * 첨부 파일 오브젝트 스토리지 설정(application.yml 의 terre.storage.*).
 *
 * <p>이름을 S3 그대로 둔다. 지금은 RustFS 를 가리키지만 S3 API 만 쓰므로, 관리형 S3 로 옮길 때
 * 코드를 고치지 않고 endpoint · region · 자격증명만 바꾸면 된다.
 *
 * @param endpoint        S3 API 주소. 컨테이너에서는 http://rustfs:9000
 * @param pathStyleAccess 주소를 {@code <endpoint>/<버킷>/<키>} 로 쓸지. RustFS 같은 자체 호스팅은 true
 * @param cacheDir        내려받은 파일을 두는 폴더. screening 이 경로로 읽어야 해서 공유 볼륨에 둔다
 * @param cacheMaxSize    캐시 폴더가 차지할 수 있는 최대 용량. 넘으면 오래된 것부터 지운다
 * @param partSize        멀티파트 업로드 조각 크기. 큰 파일을 통째로 메모리에 올리지 않기 위한 단위
 */
@ConfigurationProperties(prefix = "terre.storage")
public record ObjectStorageProperties(
		String endpoint,
		String region,
		String bucket,
		String accessKey,
		String secretKey,
		Boolean pathStyleAccess,
		Path cacheDir,
		DataSize cacheMaxSize,
		DataSize partSize) {

	/** 조각 하나를 byte[] 로 잡으므로 int 범위를 넘을 수 없다. S3 규격 상한(5GiB)보다 넉넉히 아래로 둔다. */
	private static final DataSize MAX_PART_SIZE = DataSize.ofMegabytes(256);

	public ObjectStorageProperties {
		// RustFS 는 리전을 쓰지 않지만 SDK 가 값을 요구한다
		region = region == null || region.isBlank() ? "us-east-1" : region;
		pathStyleAccess = pathStyleAccess == null || pathStyleAccess;
		cacheMaxSize = cacheMaxSize == null ? DataSize.ofGigabytes(20) : cacheMaxSize;
		// 5MiB 미만은 S3 멀티파트 규격이 허용하지 않는다(마지막 조각만 예외).
		// 위쪽도 막는다. 조각 하나를 byte[] 로 잡으므로 int 를 넘으면 음수가 되어 기동이 깨진다
		if (partSize == null || partSize.toMegabytes() < 5 || partSize.toBytes() > MAX_PART_SIZE.toBytes()) {
			partSize = DataSize.ofMegabytes(16);
		}
	}
}
